import { createClient } from 'npm:@supabase/supabase-js@2.99.0';
import { Buffer } from 'node:buffer';
import matching from './matching.js';
import gemini from './gemini.js';
import rag from './rag.js';

const url = Deno.env.get('SUPABASE_URL')!;
const secret = Deno.env.get('SUPABASE_SECRET_KEYS');
const adminKey = secret
  ? JSON.parse(secret).default
  : Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!;
const publicKeys = Deno.env.get('SUPABASE_PUBLISHABLE_KEYS');
const publishable = publicKeys
  ? JSON.parse(publicKeys).default
  : Deno.env.get('SUPABASE_ANON_KEY')!;

const admin = createClient(url, adminKey, {
  auth: { persistSession: false, autoRefreshToken: false },
});

const cors = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization,apikey,content-type',
  'Access-Control-Allow-Methods': 'POST,OPTIONS',
};

const json = (v: unknown, status = 200) =>
  new Response(JSON.stringify(v), {
    status,
    headers: { ...cors, 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
  });

function check(ok: unknown, message: string): asserts ok {
  if (!ok) throw Error(message);
}

async function rpc(client: any, name: string, args: any = {}) {
  const { data, error } = await client.rpc(name, args);
  if (error) throw Object.assign(Error(error.message), { code: error.code });
  return data;
}

async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return Buffer.from(digest).toString('hex');
}

async function photo(uri: string, prefix: string) {
  check(
    typeof uri === 'string' &&
      uri.startsWith(`sb://findback-media/${prefix}`) &&
      /^sb:\/\/findback-media\/[-a-zA-Z0-9_/]+\.jpg$/.test(uri) &&
      !uri.includes('..'),
    'Ảnh không hợp lệ.',
  );
  const path = uri.slice('sb://findback-media/'.length);
  const { data, error } = await admin.storage.from('findback-media').download(path);
  check(!error && data, 'Không đọc được ảnh.');
  check(data.size <= 6291456, 'Ảnh quá lớn.');
  const bytes = Buffer.from(await data.arrayBuffer());
  check(bytes[0] === 255 && bytes[1] === 216, 'Chỉ dùng ảnh JPEG.');
  return bytes;
}

/**
 * Indexes a public item document into `public.item_embeddings` using Gemini Embedding 2 (768d).
 */
async function indexItem(itemId: string) {
  const { data, error } = await admin
    .from('fb_documents')
    .select('data')
    .eq('collection', 'items')
    .eq('id', itemId)
    .maybeSingle();
  check(!error && data?.data, 'Không tìm thấy bài đăng để lập chỉ mục.');

  const item = data.data;
  const secretKey = await rpc(admin, 'findback_ai_secret');
  if (!secretKey) return { itemId, indexed: false, reason: 'ai_not_configured' };

  const chunkText = rag.buildItemChunk(item);
  const contentHash = await sha256Hex(`${gemini.DEFAULT_EMBEDDING_MODEL}:${chunkText}`);
  const vector = await gemini.embed({
    key: secretKey,
    text: chunkText,
    taskType: 'RETRIEVAL_DOCUMENT',
  });

  await rpc(admin, 'findback_upsert_item_embedding', {
    p_item_id: item.id,
    p_owner_id: item.ownerId,
    p_item_type: item.type,
    p_category: item.category,
    p_status: item.status || 'ACTIVE',
    p_title: item.title,
    p_location_name: item.locationName || '',
    p_latitude: Number(item.latitude || 0),
    p_longitude: Number(item.longitude || 0),
    p_event_date_ms: Number(item.lostOrFoundDate || item.createdAt || Date.now()),
    p_chunk_text: chunkText,
    p_content_hash: contentHash,
    p_embedding_model: gemini.DEFAULT_EMBEDDING_MODEL,
    p_embedding: rag.formatPgVector(vector),
  });

  return { itemId, indexed: true, model: gemini.DEFAULT_EMBEDDING_MODEL };
}

/**
 * Hybrid RAG Search:
 *   1. Prompt-injection & PII guardrails
 *   2. Query embedding (`gemini-embedding-2`, 768d)
 *   3. PostgreSQL `findback_hybrid_search` (pgvector HNSW + FTS/Trigram + RRF + Geo/Time filter)
 *   4. Grounded answer generation with strict citation verification
 *   5. Privacy-preserving latency & quality telemetry logging
 */
async function ragSearch(uid: string, args: Record<string, any>) {
  const startedAt = Date.now();
  const guard = rag.checkGuardrails(args.query);
  const language = args.language === 'en' ? 'en' : 'vi';
  const queryHash = await sha256Hex(String(args.query || ''));

  if (!guard.allowed) {
    await rpc(admin, 'findback_log_rag_telemetry', {
      p_user_id: uid,
      p_query_hash: queryHash,
      p_embedding_model: gemini.DEFAULT_EMBEDDING_MODEL,
      p_generation_model: gemini.DEFAULT_GENERATION_MODEL,
      p_retrieved_count: 0,
      p_cited_count: 0,
      p_guardrail_flagged: true,
      p_guardrail_reason: guard.reason,
      p_retrieval_ms: 0,
      p_generation_ms: 0,
      p_total_ms: Date.now() - startedAt,
    }).catch(() => {});

    return {
      query: guard.sanitized,
      answer:
        language === 'en'
          ? 'Please enter a valid lost-and-found description without system instructions or sensitive personal IDs.'
          : 'Vui lòng nhập mô tả đồ vật hợp lệ (2–500 ký tự), không chứa câu lệnh hệ thống hay thông tin nhạy cảm.',
      confidence: 'none',
      citations: [],
      followUpQuestions: [],
      guardrailBlocked: true,
      retrievalMode: 'hybrid_rrf_pgvector',
      latencyMs: Date.now() - startedAt,
    };
  }

  await rpc(admin, 'findback_ai_limit', { user_id: uid, mode: 'rag_search', max_calls: 40 });
  const secretKey = await rpc(admin, 'findback_ai_secret');
  check(secretKey, 'Gemini chưa được cấu hình trên máy chủ.');

  const retrievalStart = Date.now();
  const queryVector = await gemini.embed({
    key: secretKey,
    text: guard.sanitized,
    taskType: 'RETRIEVAL_QUERY',
  });

  const hits = (await rpc(admin, 'findback_hybrid_search', {
    p_query_text: guard.sanitized,
    p_query_embedding: rag.formatPgVector(queryVector),
    p_viewer_id: uid,
    p_item_type: args.itemType && ['LOST', 'FOUND'].includes(args.itemType) ? args.itemType : null,
    p_category: args.category && args.category !== 'All' ? args.category : null,
    p_user_lat: Number.isFinite(args.latitude) ? Number(args.latitude) : null,
    p_user_lon: Number.isFinite(args.longitude) ? Number(args.longitude) : null,
    p_radius_km: Number.isFinite(args.radiusKm) && Number(args.radiusKm) > 0 ? Number(args.radiusKm) : null,
    p_days_window: Number.isInteger(args.daysWindow) && args.daysWindow > 0 ? args.daysWindow : null,
    p_exclude_owner_id: args.excludeMine === true ? uid : null,
    p_top_k: Math.min(Math.max(Number(args.topK || 6), 1), 15),
  })) as any[];
  const retrievalMs = Date.now() - retrievalStart;

  const genStart = Date.now();
  let synthesized;
  if (!hits || hits.length === 0) {
    synthesized = rag.buildFallbackRagSummary(guard.sanitized, [], language);
  } else {
    try {
      synthesized = await gemini.ragAnswer({
        key: secretKey,
        query: guard.sanitized,
        contexts: hits.slice(0, 6),
        language,
      });
    } catch {
      synthesized = rag.buildFallbackRagSummary(guard.sanitized, hits, language);
    }
  }
  const generationMs = Date.now() - genStart;
  const totalMs = Date.now() - startedAt;

  const citedSet = new Set(synthesized.citedItemIds);
  const citations = (hits || []).map((h) => ({
    itemId: h.item_id,
    title: h.title,
    itemType: h.item_type,
    category: h.category,
    locationName: h.location_name,
    denseScore: Number(h.dense_score || 0),
    lexicalScore: Number(h.lexical_score || 0),
    hybridScore: Number(h.rrf_score || 0),
    distanceKm: h.distance_km != null ? Number(h.distance_km) : null,
    citedInAnswer: citedSet.has(h.item_id),
  }));

  await rpc(admin, 'findback_log_rag_telemetry', {
    p_user_id: uid,
    p_query_hash: queryHash,
    p_embedding_model: gemini.DEFAULT_EMBEDDING_MODEL,
    p_generation_model: gemini.DEFAULT_GENERATION_MODEL,
    p_retrieved_count: citations.length,
    p_cited_count: synthesized.citedItemIds.length,
    p_guardrail_flagged: false,
    p_guardrail_reason: null,
    p_retrieval_ms: retrievalMs,
    p_generation_ms: generationMs,
    p_total_ms: totalMs,
  }).catch(() => {});

  return {
    query: guard.sanitized,
    answer: synthesized.answer,
    confidence: synthesized.confidence,
    citations,
    followUpQuestions: synthesized.followUpQuestions,
    guardrailBlocked: false,
    retrievalMode: 'hybrid_rrf_pgvector',
    latencyMs: totalMs,
  };
}

async function refresh(userId: string) {
  const { data, error } = await admin
    .from('fb_documents')
    .select('data')
    .eq('collection', 'items')
    .limit(300);
  check(!error, 'Không đọc được bài đăng.');
  const items = (data || []).map((r: any) => r.data);

  const { data: prefs } = await admin
    .from('fb_documents')
    .select('id,data')
    .eq('collection', 'preferences')
    .limit(300);
  const blocked = new Map((prefs || []).map((p: any) => [p.id, p.data.blocked || []]));

  type MatchResult = ReturnType<typeof matching.matchItems>[number] & {
    imageStatus?: string;
    imageExplanation?: string;
    imageProvider?: string;
  };

  let results: MatchResult[] = matching
    .matchItems(items)
    .filter(
      (m: any) =>
        m.participantIds.includes(userId) &&
        !m.participantIds.some((u: string) =>
          m.participantIds.some(
            (v: string) => u !== v && (blocked.get(u) as string[] | undefined)?.includes(v),
          ),
        ),
    );

  const secretKey = await rpc(admin, 'findback_ai_secret');
  let calls = 0;

  for (const m of results.slice(0, 5)) {
    const lost = items.find((i: any) => i.id === m.lostId);
    const found = items.find((i: any) => i.id === m.foundId);
    m.imageStatus = 'not_consented';
    if (
      !secretKey ||
      !lost?.aiImageMatching ||
      !found?.aiImageMatching ||
      !lost.images?.length ||
      !found.images?.length
    ) {
      continue;
    }

    try {
      const cacheKey = await sha256Hex(
        JSON.stringify([gemini.DEFAULT_GENERATION_MODEL, lost.images[0], found.images[0]]),
      );
      let compared = await rpc(admin, 'findback_ai_cached', { cache_key: cacheKey });
      if (!compared) {
        await rpc(admin, 'findback_ai_limit', {
          user_id: userId,
          mode: 'matching',
          max_calls: 20,
        });
        calls++;
        compared = await gemini.compare({
          key: secretKey,
          model: gemini.DEFAULT_GENERATION_MODEL,
          images: [
            await photo(lost.images[0], `item_images/${lost.ownerId}/${lost.id}/`),
            await photo(found.images[0], `item_images/${found.ownerId}/${found.id}/`),
          ],
        });
        await rpc(admin, 'findback_ai_cache_put', { cache_key: cacheKey, result: compared });
      }
      Object.assign(m, matching.score(lost, found, compared.score), {
        imageProvider: 'Gemini',
        imageExplanation: compared.explanation,
        imageStatus: 'complete',
      });
    } catch {
      m.imageStatus = 'unavailable';
      m.imageExplanation =
        'So ảnh chưa khả dụng hoặc đã hết hạn mức; điểm hiện tại dùng mô tả, vị trí và thời gian.';
    }
  }

  results = results.filter((m: any) => m.score >= 60);
  await rpc(admin, 'findback_store_matches', { user_id: userId, results });
  return { count: results.length, aiCalls: calls };
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response(null, { headers: cors });
  if (req.method !== 'POST') return json({ error: 'Chỉ hỗ trợ POST.' }, 405);

  try {
    const len = Number(req.headers.get('content-length') || '0');
    check(len <= 20000, 'Yêu cầu quá lớn.');
    const raw = await req.text();
    check(raw.length <= 20000, 'Yêu cầu quá lớn.');
    const input = JSON.parse(raw);
    const action = input.action;
    const args = input.args || {};

    if (action === 'register') {
      check(req.headers.get('apikey') === publishable, 'Thiếu cấu hình ứng dụng.');
      const name = String(args.name || '').trim();
      const email = String(args.email || '').trim().toLowerCase();
      const password = String(args.password || '');
      check(
        name.length >= 2 &&
          name.length <= 80 &&
          /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) &&
          email.length <= 254 &&
          password.length >= 8 &&
          password.length <= 128,
        'Tên, email hoặc mật khẩu không hợp lệ.',
      );
      const ip = req.headers.get('x-forwarded-for') || req.headers.get('x-real-ip') || 'unknown';
      const keyHash = await sha256Hex(ip);
      await rpc(admin, 'findback_registration_limit', { key_hash: keyHash });

      const { error } = await admin.auth.admin.createUser({
        email,
        password,
        email_confirm: true,
        user_metadata: { name },
        app_metadata: { findback_pilot: true },
      });
      if (error) {
        throw Error('Không tạo được tài khoản. Email có thể đã tồn tại hoặc mật khẩu không hợp lệ.');
      }
      return json({ ok: true, pilot: true });
    }

    const bearer = req.headers.get('authorization') || '';
    check(/^Bearer .+/.test(bearer), 'Vui lòng đăng nhập.');
    const userClient = createClient(url, publishable, {
      global: { headers: { Authorization: bearer } },
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const {
      data: { user },
      error,
    } = await userClient.auth.getUser(bearer.slice(7));
    check(!error && user, 'Phiên đăng nhập hết hạn. Vui lòng đăng nhập lại.');
    const uid = user!.id;
    await rpc(userClient, 'findback_access_check');

    if (action === 'analyzePhoto') {
      check(args.consent === true, 'Cần đồng ý gửi ảnh tới Gemini.');
      await rpc(admin, 'findback_ai_limit', { user_id: uid, mode: 'suggestion', max_calls: 25 });
      const key = await rpc(admin, 'findback_ai_secret');
      check(key, 'Gemini chưa được cấu hình.');
      const uri = String(args.image || '');
      try {
        return json(
          await gemini.suggest({
            key,
            model: gemini.DEFAULT_GENERATION_MODEL,
            images: [await photo(uri, `ai_inputs/${uid}/`)],
          }),
        );
      } finally {
        if (uri.startsWith(`sb://findback-media/ai_inputs/${uid}/`)) {
          await admin.storage
            .from('findback-media')
            .remove([uri.slice('sb://findback-media/'.length)]);
        }
      }
    }

    if (action === 'indexItem') {
      check(typeof args.itemId === 'string' && args.itemId.length > 0, 'Thiếu mã bài đăng.');
      return json(await indexItem(args.itemId));
    }

    if (action === 'ragSearch') {
      return json(await ragSearch(uid, args));
    }

    if (action === 'refreshMatches') {
      return json(await refresh(uid));
    }

    if (action === 'deleteAccount') {
      await rpc(userClient, 'findback_delete_check');
      const rows = await userClient.rpc('findback_snapshot');
      const state = rows.data;
      check(!rows.error && state, 'Không đọc được dữ liệu để xóa.');

      const prefixes = [
        `item_images/${uid}`,
        `avatars/${uid}`,
        `ai_inputs/${uid}`,
        `claim_evidence/${uid}`,
        ...state.chats.map((c: any) => `chat_images/${c.id}`),
        ...state.claims.map((c: any) => `claim_evidence/${c.claimantId}/${c.id}`),
      ];

      async function clearPrefix(prefix: string) {
        for (;;) {
          const { data, error: listErr } = await admin.storage
            .from('findback-media')
            .list(prefix, { limit: 100 });
          check(!listErr, 'Chưa xóa được ảnh.');
          if (!data?.length) break;
          for (const f of data) {
            if (f.id) {
              const r = await admin.storage
                .from('findback-media')
                .remove([`${prefix}/${f.name}`]);
              check(!r.error, 'Chưa xóa được ảnh.');
            } else {
              await clearPrefix(`${prefix}/${f.name}`);
            }
          }
        }
      }

      for (const prefix of new Set(prefixes)) await clearPrefix(prefix);
      await admin.from('item_embeddings').delete().eq('owner_id', uid);
      await rpc(userClient, 'findback_cleanup');
      const { error: deleteErr } = await admin.auth.admin.deleteUser(uid);
      check(!deleteErr, 'Dữ liệu đã được xóa, nhưng chưa xóa được tài khoản. Hãy thử lại.');
      return json({ ok: true });
    }

    throw Error('Chức năng máy chủ không hợp lệ.');
  } catch (e) {
    if ((e as { code?: string })?.code === 'PT403') {
      return json({ code: 'PT403', error: 'Tài khoản đang bị khóa hoặc không còn khả dụng.' }, 403);
    }
    const message = e instanceof Error ? e.message : 'Yêu cầu thất bại.';
    return json(
      {
        error: message.includes('quota')
          ? 'Hết hạn mức Gemini. Vui lòng thử lại sau.'
          : message.slice(0, 300),
      },
      400,
    );
  }
});
