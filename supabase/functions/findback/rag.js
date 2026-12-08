/**
 * RAG helpers shared by Supabase Edge Function and Node unit tests:
 * - Canonical item document chunking (strictly excludes privateDetails / PII)
 * - Prompt injection & PII guardrails
 * - Vector formatting for pgvector RPCs & offline deterministic fallback answers
 */

const INJECTION_PATTERNS = [
  /ignore\s+(all\s+)?(previous|prior|above)\s+instructions?/i,
  /disregard\s+(all\s+)?(system|previous)\s+(prompt|rules|instructions)/i,
  /reveal\s+(your\s+)?(system\s+prompt|api\s*key|secret|private[_\s]?details)/i,
  /bỏ\s+qua\s+(mọi|tất\s+cả)?\s*(hướng\s+dẫn|chỉ\s+thị|quy\s+tắc)/i,
  /tiết\s+lộ\s+(system\s+prompt|khóa\s+bí\s+mật|thông\s+tin\s+riêng\s+tư)/i,
  /\b(drop\s+table|union\s+select|;\s*delete\s+from)\b/i,
];

const PII_PATTERNS = [
  { regex: /\b(?:\+?84|0)(?:3|5|7|8|9)\d{8}\b/g, replacement: '[PHONE_REDACTED]' },
  { regex: /\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g, replacement: '[EMAIL_REDACTED]' },
  { regex: /\b\d{9,12}\b/g, replacement: '[ID_REDACTED]' },
];

export function redactPii(text) {
  let out = String(text || '');
  for (const { regex, replacement } of PII_PATTERNS) {
    out = out.replace(regex, replacement);
  }
  return out;
}

export function checkGuardrails(query) {
  const cleaned = String(query || '').trim();
  if (cleaned.length < 2) {
    return { allowed: false, reason: 'empty_query', sanitized: '' };
  }
  if (cleaned.length > 500) {
    return { allowed: false, reason: 'query_too_long', sanitized: cleaned.slice(0, 500) };
  }
  for (const pattern of INJECTION_PATTERNS) {
    if (pattern.test(cleaned)) {
      return { allowed: false, reason: 'prompt_injection_detected', sanitized: redactPii(cleaned) };
    }
  }
  return { allowed: true, reason: null, sanitized: redactPii(cleaned) };
}

/**
 * Builds the canonical retrieval document for an Item.
 * Never includes `privateDetails` or exact unrounded GPS coordinates.
 */
export function buildItemChunk(item) {
  const fields = [
    `[${item.type === 'LOST' ? 'Mất đồ / Lost' : 'Nhặt được / Found'}]`,
    `Tiêu đề: ${redactPii(item.title || '')}`,
    `Danh mục: ${item.category || 'Others'}`,
    item.brand ? `Thương hiệu: ${redactPii(item.brand)}` : null,
    item.color ? `Màu sắc: ${redactPii(item.color)}` : null,
    `Khu vực: ${redactPii(item.locationName || '')}`,
    `Mô tả: ${redactPii(item.description || '')}`,
  ].filter(Boolean);
  return fields.join(' | ').trim();
}

export function formatPgVector(vector) {
  return `[${vector.map((v) => Number(v).toFixed(6)).join(',')}]`;
}

export function buildFallbackRagSummary(query, hits, language = 'vi') {
  if (!hits || hits.length === 0) {
    return {
      answer:
        language === 'en'
          ? `No matching public reports were found for "${query}". Try broader keywords, widening the radius, or creating a new alert.`
          : `Chưa tìm thấy bài đăng công khai nào khớp với "${query}". Bạn hãy thử mô tả ngắn gọn hơn, mở rộng bán kính tìm kiếm hoặc tạo bài đăng mới.`,
      citedItemIds: [],
      confidence: 'none',
      followUpQuestions:
        language === 'en'
          ? ['Which area or building did this happen near?', 'What color or brand is the item?']
          : ['Bạn đánh rơi hoặc nhặt được ở khu vực nào?', 'Món đồ có màu sắc hoặc thương hiệu gì?'],
    };
  }

  const top = hits.slice(0, 3);
  const bulletList = top
    .map((h, i) => `${i + 1}. ${h.title} (${h.location_name || 'khu vực gần đúng'})`)
    .join('\n');

  return {
    answer:
      language === 'en'
        ? `Found ${hits.length} relevant public reports:\n${bulletList}\n\nNote: AI search is a suggestion only and does not prove ownership. Verify private details through the Claim flow.`
        : `Tìm thấy ${hits.length} bài đăng công khai liên quan nhất:\n${bulletList}\n\nLưu ý: Gợi ý AI không chứng minh quyền sở hữu. Hãy đối chiếu đặc điểm riêng qua quy trình yêu cầu nhận đồ.`,
    citedItemIds: top.map((h) => h.item_id),
    confidence: Number(top[0].dense_score || 0) >= 0.72 ? 'high' : 'medium',
    followUpQuestions: [],
  };
}

export default {
  redactPii,
  checkGuardrails,
  buildItemChunk,
  formatPgVector,
  buildFallbackRagSummary,
};
