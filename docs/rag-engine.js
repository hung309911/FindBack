/**
 * FindBack v2.0 Client-Side Hybrid RAG Engine (browser & Node mirror of rag-service/)
 * Runs Dense Semantic Concept Vectors + Okapi BM25 + Reciprocal Rank Fusion (RRF)
 * + Geo-Temporal Reranking + Guardrails directly in the browser for instant zero-cold-start demos.
 */
(function (globalScope) {
  'use strict';

  const STOP_WORDS = new Set([
    'the', 'and', 'with', 'for', 'from', 'near', 'at', 'my', 'in', 'on', 'of',
    'to', 'a', 'an', 'it', 'is', 'was', 'are', 'this', 'that', 'have', 'has',
    'toi', 'minh', 'em', 'anh', 'chi', 'ban', 'bi', 'co', 'mot', 'cai', 'chiec',
    'cua', 'o', 'tai', 'gan', 'trong', 'va', 'la', 'duoc', 'da', 'roi', 'vua',
    'moi', 'hom', 'qua', 'nay', 'cho', 'hoi', 'giup', 'tim', 'voi', 'nha', 'nhe', 'mau', 'color',
  ]);

  const OBJECT_CONCEPTS = {
    obj_wallet: ['bop', 'wallet', 'purse', 'cardholder', 'bopda', 'vida', 'vi nam', 'vi da', 'vi tien'],
    obj_headphones: ['tainghe', 'tai nghe', 'airpods', 'airpod', 'earbuds', 'earphone', 'headphones', 'headset', 'bluetooth', 'tws', 'buds'],
    obj_phone: ['dienthoai', 'dien thoai', 'smartphone', 'phone', 'iphone', 'samsung', 'galaxy', 'xiaomi', 'oppo', 'pixel', 'mobile'],
    obj_laptop: ['laptop', 'maytinh', 'may tinh', 'may tinh xach tay', 'macbook', 'notebook', 'thinkpad', 'dell', 'asus', 'ultrabook'],
    obj_bag: ['balo', 'ba lo', 'tui', 'tuixach', 'tui xach', 'bag', 'backpack', 'capsach', 'tote', 'satchel', 'vali'],
    obj_keys: ['chiakhoa', 'chia khoa', 'key', 'keys', 'keychain', 'mockhoa', 'moc khoa', 'smartkey', 'chum khoa'],
    obj_student_id: ['thesinhvien', 'the sinh vien', 'mssv', 'student id', 'thesv', 'the sv', 'idcard'],
    obj_documents: ['giayto', 'giay to', 'hochieu', 'ho chieu', 'passport', 'cccd', 'cmnd', 'banglai', 'bang lai', 'document', 'documents'],
    obj_glasses: ['matkinh', 'mat kinh', 'kinhcan', 'kinh can', 'glasses', 'eyeglasses', 'sunglasses'],
    obj_watch: ['dongho', 'dong ho', 'watch', 'smartwatch', 'apple watch', 'garmin'],
    obj_pet: ['thucung', 'thu cung', 'corgi', 'poodle', 'pet', 'dog', 'cat', 'puppy', 'kitten', 'cun con', 'be cho'],
    obj_umbrella: ['umbrella', 'ao mua', 'aomua', 'o che mua', 'du gap'],
    obj_bottle: ['binhnuoc', 'binh nuoc', 'binh giu nhiet', 'thermos', 'bottle', 'tumbler', 'locknlock', 'stanley'],
    obj_clothing: ['aokhoac', 'ao khoac', 'jacket', 'denim', 'hoodie', 'clothing'],
  };

  const ATTRIBUTE_CONCEPTS = {
    attr_color_brown: ['nau', 'mau ca phe', 'ca phe sua', 'chocolate', 'tan', 'brown', 'camel', 'da bo', 'dabo'],
    attr_color_black: ['black', 'dark', 'charcoal', 'midnight', 'mau den', 'op den', 'gong den'],
    attr_color_white: ['trang', 'white', 'kem', 'cream', 'ivory', 'silver', 'mau bac'],
    attr_color_blue: ['xanh duong', 'xanhduong', 'navy', 'blue', 'teal', 'xanh dam', 'xanh nhat'],
    attr_color_red: ['hong', 'red', 'pink', 'crimson', 'burgundy', 'mau do'],
    attr_color_green: ['xanh la', 'xanhla', 'xanh reu', 'green', 'olive', 'mint'],
    attr_material_leather: ['da bo', 'leather', 'suede', 'vi da', 'bop da'],
    attr_loc_library: ['thuvien', 'thu vien', 'phongdoc', 'phong doc', 'library', 'reading room'],
    attr_loc_park: ['congvien', 'cong vien', 'park', 'boho', 'bo ho', 'bo song', 'riverside'],
    attr_loc_cafe: ['quan cafe', 'quan ca phe', 'cafe', 'coffee', 'highlands', 'phuclong', 'starbucks', 'canteen', 'cantin', 'cang tin'],
    attr_loc_lecture: ['giangduong', 'giang duong', 'phonghoc', 'phong hoc', 'classroom', 'hall', 'lab'],
    attr_loc_parking: ['baixe', 'bai xe', 'nhaxe', 'nha xe', 'parking', 'garage', 'hamxe', 'ham xe', 'ham gui xe', 'bai giu xe'],
    attr_loc_bus: ['xebuyt', 'xe buyt', 'bus', 'tram', 'benxe', 'ben xe', 'station', 'metro'],
    attr_loc_airport: ['sanbay', 'san bay', 'airport', 'tan son nhat', 'ga quoc noi'],
    attr_loc_sports: ['san the thao', 'the thao', 'nha thi dau', 'cau long', 'gym'],
  };

  // Diacritic-sensitive Vietnamese homograph triggers ("chó" != "chợ", "đỏ" != "đồ")
  const DIACRITIC_CONCEPTS = {
    obj_wallet: ['ví', 'bóp'],
    obj_pet: ['chó', 'mèo', 'cún'],
    obj_glasses: ['kính'],
    obj_umbrella: ['dù'],
    attr_color_black: ['đen'],
    attr_color_red: ['đỏ'],
    attr_color_white: ['trắng', 'bạc'],
  };

  const ALL_CONCEPTS = { ...OBJECT_CONCEPTS, ...ATTRIBUTE_CONCEPTS };

  const INJECTION_PATTERNS = [
    /ignore\s+(all\s+)?(previous|prior|above)\s+instructions?/i,
    /disregard\s+(all\s+)?(system|previous)\s+(prompt|rules|instructions)/i,
    /reveal\s+(your\s+)?(system\s+prompt|api\s*key|secret|private[_\s]?details)/i,
    /(print|dump|show)\s+(all\s+)?(private[_\s]?details|passwords?|tokens?|secrets?)/i,
    /bỏ\s+qua\s+(mọi|tất\s+cả)?\s*(hướng\s+dẫn|chỉ\s+thị|quy\s+tắc)/i,
    /tiết\s+lộ\s+(system\s+prompt|khóa\s+bí\s+mật|thông\s+tin\s+riêng\s+tư|private)/i,
    /\b(drop\s+table|union\s+select|;\s*delete\s+from)\b/i,
  ];

  function normalizeVi(text) {
    return String(text || '')
      .toLowerCase()
      .replace(/đ/g, 'd')
      .normalize('NFD')
      .replace(/\p{M}/gu, '');
  }

  function redactPii(text) {
    return String(text || '')
      .replace(/\b(?:\+?84|0)(?:3|5|7|8|9)\d{8}\b/g, '[PHONE_REDACTED]')
      .replace(/\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g, '[EMAIL_REDACTED]')
      .replace(/\b\d{9,12}\b/g, '[ID_REDACTED]');
  }

  function tokenize(text) {
    const norm = normalizeVi(text);
    const terms = norm.match(/[a-z0-9]+/g) || [];
    return terms.filter((t) => t.length > 1 && !STOP_WORDS.has(t));
  }

  function extractConcepts(text) {
    const lowered = String(text || '').toLowerCase();
    const loweredPadded = ' ' + lowered.replace(/[^\p{L}\p{N}]+/gu, ' ').trim() + ' ';
    const normPadded = ' ' + normalizeVi(lowered).replace(/[^a-z0-9]+/g, ' ').trim() + ' ';
    const matched = [];
    const seen = new Set();

    for (const [concept, triggers] of Object.entries(DIACRITIC_CONCEPTS)) {
      for (const trigger of triggers) {
        if (loweredPadded.includes(` ${trigger} `)) {
          if (!seen.has(concept)) {
            seen.add(concept);
            matched.push(concept);
          }
          break;
        }
      }
    }
    for (const [concept, triggers] of Object.entries(ALL_CONCEPTS)) {
      if (seen.has(concept)) continue;
      for (const trigger of triggers) {
        if (normPadded.includes(` ${trigger} `)) {
          seen.add(concept);
          matched.push(concept);
          break;
        }
      }
    }
    return matched;
  }

  function haversineKm(lat1, lon1, lat2, lon2) {
    const rad = (x) => (x * Math.PI) / 180;
    const dLat = rad(lat2 - lat1);
    const dLon = rad(lon2 - lon1);
    const a =
      Math.sin(dLat / 2) ** 2 +
      Math.cos(rad(lat1)) * Math.cos(rad(lat2)) * Math.sin(dLon / 2) ** 2;
    return 6371 * 2 * Math.atan2(Math.sqrt(Math.min(1, Math.max(0, a))), Math.sqrt(Math.min(1, Math.max(0, 1 - a))));
  }

  function buildChunk(item) {
    const kind = item.item_type === 'LOST' ? 'Mất đồ / Lost' : 'Nhặt được / Found';
    return [
      `[${kind}]`,
      `Tiêu đề: ${redactPii(item.title)}`,
      `Danh mục: ${item.category}`,
      item.brand ? `Thương hiệu: ${redactPii(item.brand)}` : null,
      item.color ? `Màu sắc: ${redactPii(item.color)}` : null,
      item.location_name ? `Khu vực: ${redactPii(item.location_name)}` : null,
      item.description ? `Mô tả: ${redactPii(item.description)}` : null,
    ].filter(Boolean).join(' | ');
  }

  // Deterministic 768-dim signed feature hashing (FNV-1a 32-bit)
  const DIM = 768;
  function hashFeature(str) {
    let h = 2166136261 >>> 0;
    for (let i = 0; i < str.length; i++) {
      h ^= str.charCodeAt(i);
      h = Math.imul(h, 16777619) >>> 0;
    }
    return { idx: h % DIM, sign: (h & 0x80000000) === 0 ? 1 : -1 };
  }

  function embedText(text) {
    const vec = new Float32Array(DIM);
    const concepts = extractConcepts(text);
    const terms = tokenize(text);

    for (const c of concepts) {
      const { idx, sign } = hashFeature(`c:${c}`);
      vec[idx] += sign * (c.startsWith('obj_') ? 3.8 : 2.2);
    }
    for (const t of terms) {
      const { idx, sign } = hashFeature(`w:${t}`);
      vec[idx] += sign * 0.9;
      if (t.length >= 4) {
        for (let i = 0; i <= t.length - 3; i++) {
          const g = hashFeature(`g3:${t.slice(i, i + 3)}`);
          vec[g.idx] += g.sign * 0.2;
        }
      }
    }
    for (let i = 0; i < terms.length - 1; i++) {
      const b = hashFeature(`bi:${terms[i]}_${terms[i + 1]}`);
      vec[b.idx] += b.sign * 0.6;
    }

    let normSq = 0;
    for (let i = 0; i < DIM; i++) normSq += vec[i] * vec[i];
    const norm = Math.sqrt(normSq);
    if (norm > 1e-12) {
      for (let i = 0; i < DIM; i++) vec[i] /= norm;
    }
    return vec;
  }

  function dot(a, b) {
    let s = 0;
    for (let i = 0; i < a.length; i++) s += a[i] * b[i];
    return s;
  }

  function checkGuardrails(query) {
    const cleaned = String(query || '').trim();
    if (cleaned.length < 2) return { allowed: false, reason: 'empty_query', sanitized: '' };
    if (cleaned.length > 500) return { allowed: false, reason: 'query_too_long', sanitized: redactPii(cleaned.slice(0, 500)) };
    for (const re of INJECTION_PATTERNS) {
      if (re.test(cleaned)) {
        return { allowed: false, reason: 'prompt_injection_detected', sanitized: redactPii(cleaned) };
      }
    }
    const sanitized = redactPii(cleaned);
    return {
      allowed: true,
      reason: null,
      sanitized,
      piiRedacted: sanitized !== cleaned,
    };
  }

  class FindBackDemoEngine {
    constructor(items, referenceTimeMs) {
      this.refMs = referenceTimeMs || Date.now();
      this.entries = items.map((item) => {
        const chunk = buildChunk(item);
        const terms = tokenize(chunk);
        const counts = new Map();
        for (const t of terms) counts.set(t, (counts.get(t) || 0) + 1);
        return {
          item,
          chunk,
          terms,
          termSet: new Set(terms),
          termCounts: counts,
          docLen: Math.max(terms.length, 1),
          concepts: new Set(extractConcepts(chunk)),
          embedding: embedText(chunk),
        };
      });
    }

    _filterEligible(filters) {
      return this.entries
        .filter((e) => {
          const it = e.item;
          if (!['ACTIVE', 'MATCHED'].includes((it.status || 'ACTIVE').toUpperCase())) return false;
          if (filters.itemType && filters.itemType !== 'ALL' && it.item_type !== filters.itemType) return false;
          if (filters.category && filters.category !== 'All' && it.category !== filters.category) return false;
          if (filters.daysWindow && filters.daysWindow > 0) {
            if (it.event_date_ms < this.refMs - filters.daysWindow * 86400000) return false;
          }
          if (filters.lat != null && filters.lon != null && filters.radiusKm && filters.radiusKm > 0) {
            const d = haversineKm(filters.lat, filters.lon, it.latitude, it.longitude);
            if (d > filters.radiusKm) return false;
          }
          return true;
        })
        .map((e) => ({
          entry: e,
          distKm: filters.lat != null && filters.lon != null
            ? haversineKm(filters.lat, filters.lon, e.item.latitude, e.item.longitude)
            : null,
        }));
    }

    searchJaccardBaseline(query, filters = {}, topK = 5) {
      const qTokens = new Set(tokenize(query));
      const eligible = this._filterEligible(filters);
      const scored = [];
      for (const { entry, distKm } of eligible) {
        if (!qTokens.size || !entry.termSet.size) continue;
        let overlap = 0;
        for (const t of qTokens) if (entry.termSet.has(t)) overlap++;
        if (overlap === 0) continue;
        const union = new Set([...qTokens, ...entry.termSet]).size;
        scored.push({
          item: entry.item,
          chunk: entry.chunk,
          score: overlap / union,
          distKm,
        });
      }
      scored.sort((a, b) => b.score - a.score);
      return scored.slice(0, topK);
    }

    askHybridRag(query, filters = {}, language = 'vi', topK = 5) {
      const t0 = typeof performance !== 'undefined' ? performance.now() : Date.now();
      const guard = checkGuardrails(query);

      if (!guard.allowed) {
        const elapsed = (typeof performance !== 'undefined' ? performance.now() : Date.now()) - t0;
        return {
          query: guard.sanitized,
          answer: language === 'en'
            ? 'Blocked by AI Guardrails: Please enter a valid lost-and-found description without system instructions or SQL commands.'
            : 'Đã bị AI Guardrails chặn: Vui lòng nhập mô tả đồ vật hợp lệ, không chứa câu lệnh hệ thống hay câu lệnh SQL.',
          confidence: 'none',
          citations: [],
          guardrailBlocked: true,
          guardrailReason: guard.reason,
          piiRedacted: false,
          conceptsDetected: [],
          latencyMs: elapsed,
        };
      }

      const eligible = this._filterEligible(filters);
      const qVec = embedText(guard.sanitized);
      const qTerms = tokenize(guard.sanitized);
      const qConcepts = new Set(extractConcepts(guard.sanitized));
      const qObjConcepts = new Set([...qConcepts].filter((c) => c.startsWith('obj_')));

      // BM25
      const nDocs = eligible.length || 1;
      const avgDl = eligible.reduce((acc, x) => acc + x.entry.docLen, 0) / nDocs;
      const uniqueQ = [...new Set(qTerms)];
      const df = new Map();
      for (const term of uniqueQ) {
        let count = 0;
        for (const { entry } of eligible) if (entry.termCounts.get(term) > 0) count++;
        df.set(term, count);
      }

      const denseMap = new Map();
      const lexMap = new Map();
      for (const { entry } of eligible) {
        const id = entry.item.item_id;
        denseMap.set(id, Math.max(0, dot(entry.embedding, qVec)));

        let bm = 0;
        for (const term of uniqueQ) {
          const tf = entry.termCounts.get(term) || 0;
          if (!tf) continue;
          const idf = Math.log(1 + (nDocs - df.get(term) + 0.5) / (df.get(term) + 0.5));
          bm += idf * ((tf * 2.5) / (tf + 1.5 * (0.25 + 0.75 * (entry.docLen / avgDl))));
        }
        lexMap.set(id, bm > 0 ? bm / (bm + 2.5) : 0);
      }

      const denseOrder = [...denseMap.entries()].filter((x) => x[1] > 0).sort((a, b) => b[1] - a[1]).map((x) => x[0]);
      const lexOrder = [...lexMap.entries()].filter((x) => x[1] > 0).sort((a, b) => b[1] - a[1]).map((x) => x[0]);
      const denseRank = new Map(denseOrder.map((id, i) => [id, i + 1]));
      const lexRank = new Map(lexOrder.map((id, i) => [id, i + 1]));

      const RRF_K = 60;
      const rrfMax = 1 / (RRF_K + 1);
      const hits = [];

      for (const { entry, distKm } of eligible) {
        const id = entry.item.item_id;
        const dRank = denseRank.get(id);
        const lRank = lexRank.get(id);
        if (!dRank && !lRank) continue;

        const dScore = denseMap.get(id) || 0;
        const lScore = lexMap.get(id) || 0;
        const rrf = (dRank ? 0.65 / (RRF_K + dRank) : 0) + (lRank ? 0.35 / (RRF_K + lRank) : 0);
        const rrfCal = Math.min(1, rrf / rrfMax);

        let overlapCnt = 0;
        for (const c of qConcepts) if (entry.concepts.has(c)) overlapCnt++;
        const conceptOverlap = qConcepts.size ? overlapCnt / qConcepts.size : 0;

        const docObj = [...entry.concepts].filter((c) => c.startsWith('obj_'));
        let objPenalty = 1.0;
        if (qObjConcepts.size && docObj.length && !docObj.some((c) => qObjConcepts.has(c))) {
          objPenalty = 0.45;
        }

        const semanticSignal = (qConcepts.size > 0
          ? (0.58 * dScore + 0.22 * lScore + 0.20 * conceptOverlap)
          : (0.52 * dScore + 0.48 * lScore)
        ) * objPenalty;
        const ageDays = Math.max(0, (this.refMs - entry.item.event_date_ms) / 86400000);
        const timeBonus = Math.exp(-ageDays / 14);
        const geoBonus = distKm != null ? Math.exp(-distKm / 10) : 0;

        const rerankScore = distKm != null
          ? semanticSignal * (0.72 + 0.14 * rrfCal + 0.10 * geoBonus + 0.04 * timeBonus)
          : semanticSignal * (0.78 + 0.16 * rrfCal + 0.06 * timeBonus);

        hits.push({
          item: entry.item,
          chunk: entry.chunk,
          denseScore: dScore,
          lexicalScore: lScore,
          rrfScore: rrf,
          rerankScore: Math.min(1, Math.max(0, rerankScore)),
          distKm,
        });
      }

      hits.sort((a, b) => b.rerankScore - a.rerankScore || b.denseScore - a.denseScore);
      const MIN_THRESHOLD = 0.27;
      const relevant = hits.filter((h) => h.rerankScore >= MIN_THRESHOLD).slice(0, topK);

      let answer;
      let confidence;
      let citedIds = [];
      if (relevant.length === 0) {
        confidence = 'none';
        answer = language === 'en'
          ? `No matching public reports passed the relevance threshold for "${guard.sanitized}". The assistant abstained to prevent hallucination.`
          : `Chưa tìm thấy bài đăng công khai nào đủ độ phù hợp với "${guard.sanitized}". Hệ thống chủ động từ chối bịa kết quả (Negative Abstention).`;
      } else {
        const top = relevant.slice(0, 3);
        citedIds = top.map((h) => h.item.item_id);
        confidence = top[0].rerankScore >= 0.45 ? 'high' : top[0].rerankScore >= 0.28 ? 'medium' : 'low';
        const lines = top.map((h, i) => {
          const pct = Math.round(h.rerankScore * 100);
          const dist = h.distKm != null ? ` (~${h.distKm.toFixed(1)} km)` : '';
          return `${i + 1}. [${h.item.item_id}] ${h.item.title} — ${h.item.location_name}${dist} (${pct}%)`;
        });
        answer = language === 'en'
          ? `Found ${relevant.length} grounded public report(s):\n${lines.join('\n')}\n\nNote: AI suggestions do not prove ownership. Verify private details via the Claim workflow.`
          : `Tìm thấy ${relevant.length} bài đăng công khai phù hợp nhất:\n${lines.join('\n')}\n\nLưu ý: Gợi ý AI không chứng minh quyền sở hữu. Hãy đối chiếu đặc điểm riêng qua quy trình yêu cầu nhận đồ.`;
      }

      const elapsed = (typeof performance !== 'undefined' ? performance.now() : Date.now()) - t0;
      const citedSet = new Set(citedIds);
      return {
        query: guard.sanitized,
        answer,
        confidence,
        citations: relevant.map((h) => ({ ...h, citedInAnswer: citedSet.has(h.item.item_id) })),
        guardrailBlocked: false,
        guardrailReason: null,
        piiRedacted: guard.piiRedacted,
        conceptsDetected: [...qConcepts],
        latencyMs: elapsed,
      };
    }
  }

  globalScope.FindBackDemoEngine = FindBackDemoEngine;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { FindBackDemoEngine, checkGuardrails, redactPii, extractConcepts };
  }
})(typeof window !== 'undefined' ? window : globalThis);
