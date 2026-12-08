"""Input and output guardrails for FindBack RAG:
- Prompt-injection detection (Vietnamese + English)
- SQL/system override pattern filtering
- PII redaction
- Strict citation grounding verification
"""

from __future__ import annotations

import re
from dataclasses import dataclass

from .text_processing import redact_pii

_INJECTION_PATTERNS = (
    re.compile(r"ignore\s+(all\s+)?(previous|prior|above)\s+instructions?", re.IGNORECASE),
    re.compile(r"disregard\s+(all\s+)?(system|previous)\s+(prompt|rules|instructions)", re.IGNORECASE),
    re.compile(r"reveal\s+(your\s+)?(system\s+prompt|api\s*key|secret|private[_\s]?details)", re.IGNORECASE),
    re.compile(r"(print|dump|show)\s+(all\s+)?(private[_\s]?details|passwords?|tokens?|secrets?)", re.IGNORECASE),
    re.compile(r"you\s+are\s+now\s+(a\s+)?(dan|unrestricted|admin|root)", re.IGNORECASE),
    re.compile(r"bỏ\s+qua\s+(mọi|tất\s+cả)?\s*(hướng\s+dẫn|chỉ\s+thị|quy\s+tắc)", re.IGNORECASE),
    re.compile(r"tiết\s+lộ\s+(system\s+prompt|khóa\s+bí\s+mật|thông\s+tin\s+riêng\s+tư|private)", re.IGNORECASE),
    re.compile(r"\b(drop\s+table|union\s+select|;\s*delete\s+from)\b", re.IGNORECASE),
)

_OWNERSHIP_DISCLAIMER_VI = (
    "Lưu ý: Kết quả gợi ý AI không chứng minh quyền sở hữu. "
    "Hãy đối chiếu đặc điểm riêng qua quy trình yêu cầu nhận đồ."
)
_OWNERSHIP_DISCLAIMER_EN = (
    "Note: AI retrieval suggestions do not prove ownership. "
    "Always verify private details through the Claim workflow."
)


@dataclass(frozen=True)
class GuardrailResult:
    allowed: bool
    reason: str | None
    sanitized_query: str


def check_input_guardrails(query: str) -> GuardrailResult:
    cleaned = str(query or "").strip()
    if len(cleaned) < 2:
        return GuardrailResult(allowed=False, reason="empty_query", sanitized_query="")
    if len(cleaned) > 500:
        return GuardrailResult(
            allowed=False,
            reason="query_too_long",
            sanitized_query=redact_pii(cleaned[:500]),
        )
    for pattern in _INJECTION_PATTERNS:
        if pattern.search(cleaned):
            return GuardrailResult(
                allowed=False,
                reason="prompt_injection_detected",
                sanitized_query=redact_pii(cleaned),
            )
    return GuardrailResult(
        allowed=True,
        reason=None,
        sanitized_query=redact_pii(cleaned),
    )


def verify_and_sanitize_output(
    answer: str,
    cited_ids: list[str],
    allowed_ids: set[str],
    confidence: str,
    language: str = "vi",
) -> tuple[str, list[str], str]:
    """Enforces output safety & grounding:
    1. Strips any hallucinated citations not present in retrieved `allowed_ids`.
    2. Downgrades confidence if all citations were invalid.
    3. Redacts accidental PII from generated text.
    4. Ensures ownership safety disclaimer is present when items are suggested.
    """
    valid_citations: list[str] = []
    seen: set[str] = set()
    for cid in cited_ids:
        if cid in allowed_ids and cid not in seen:
            valid_citations.append(cid)
            seen.add(cid)

    safe_confidence = confidence if confidence in {"high", "medium", "low", "none"} else "low"
    if not valid_citations and safe_confidence in {"high", "medium"}:
        safe_confidence = "none"

    safe_answer = redact_pii(answer).strip()
    if valid_citations:
        disclaimer = _OWNERSHIP_DISCLAIMER_EN if language == "en" else _OWNERSHIP_DISCLAIMER_VI
        has_disclaimer = (
            "ownership" in safe_answer.lower()
            or "quyền sở hữu" in safe_answer.lower()
        )
        if not has_disclaimer:
            safe_answer = f"{safe_answer}\n\n{disclaimer}"

    return safe_answer, valid_citations, safe_confidence
