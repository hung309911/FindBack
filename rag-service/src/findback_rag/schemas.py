"""Typed domain schemas for the FindBack RAG pipeline."""

from __future__ import annotations

import time
from dataclasses import asdict, dataclass, field
from typing import Any


@dataclass(frozen=True)
class ItemDocument:
    """Public lost/found report record eligible for RAG indexing.

    Note: `private_details` is intentionally excluded from this schema to enforce
    data minimization and prevent hidden ownership proof from entering the index.
    """

    item_id: str
    owner_id: str
    item_type: str  # "LOST" | "FOUND"
    title: str
    description: str
    category: str = "Others"
    brand: str = ""
    color: str = ""
    location_name: str = ""
    latitude: float = 10.777
    longitude: float = 106.695
    event_date_ms: int = field(default_factory=lambda: int(time.time() * 1000))
    status: str = "ACTIVE"

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "ItemDocument":
        item_type = str(raw.get("item_type") or raw.get("type") or "FOUND").upper()
        if item_type not in {"LOST", "FOUND"}:
            raise ValueError(f"Unsupported item_type: {item_type}")
        return cls(
            item_id=str(raw.get("item_id") or raw["id"]),
            owner_id=str(raw.get("owner_id") or raw.get("ownerId") or "anonymous"),
            item_type=item_type,
            title=str(raw["title"]).strip(),
            description=str(raw.get("description", "")).strip(),
            category=str(raw.get("category", "Others")).strip() or "Others",
            brand=str(raw.get("brand", "")).strip(),
            color=str(raw.get("color", "")).strip(),
            location_name=str(raw.get("location_name") or raw.get("locationName") or "").strip(),
            latitude=round(float(raw.get("latitude", 10.777)), 3),
            longitude=round(float(raw.get("longitude", 106.695)), 3),
            event_date_ms=int(
                raw.get("event_date_ms")
                or raw.get("lostOrFoundDate")
                or int(time.time() * 1000)
            ),
            status=str(raw.get("status", "ACTIVE")).upper(),
        )

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class SearchFilters:
    item_type: str | None = None  # "LOST" | "FOUND" | None
    category: str | None = None
    user_lat: float | None = None
    user_lon: float | None = None
    radius_km: float | None = None
    days_window: int | None = None
    exclude_owner_id: str | None = None
    blocked_user_ids: tuple[str, ...] = ()
    reference_time_ms: int | None = None


@dataclass
class RetrievalHit:
    item: ItemDocument
    chunk_text: str
    dense_score: float = 0.0
    lexical_score: float = 0.0
    rrf_score: float = 0.0
    rerank_score: float = 0.0
    distance_km: float | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "itemId": self.item.item_id,
            "itemType": self.item.item_type,
            "title": self.item.title,
            "category": self.item.category,
            "brand": self.item.brand,
            "color": self.item.color,
            "locationName": self.item.location_name,
            "denseScore": round(self.dense_score, 4),
            "lexicalScore": round(self.lexical_score, 4),
            "hybridScore": round(self.rrf_score, 4),
            "rerankScore": round(self.rerank_score, 4),
            "distanceKm": round(self.distance_km, 2) if self.distance_km is not None else None,
        }


@dataclass(frozen=True)
class Citation:
    item_id: str
    title: str
    item_type: str
    category: str
    location_name: str
    dense_score: float
    lexical_score: float
    hybrid_score: float
    rerank_score: float
    distance_km: float | None
    cited_in_answer: bool

    def to_dict(self) -> dict[str, Any]:
        return {
            "itemId": self.item_id,
            "title": self.title,
            "itemType": self.item_type,
            "category": self.category,
            "locationName": self.location_name,
            "denseScore": round(self.dense_score, 4),
            "lexicalScore": round(self.lexical_score, 4),
            "hybridScore": round(self.hybrid_score, 4),
            "rerankScore": round(self.rerank_score, 4),
            "distanceKm": round(self.distance_km, 2) if self.distance_km is not None else None,
            "citedInAnswer": self.cited_in_answer,
        }


@dataclass(frozen=True)
class RAGResponse:
    query: str
    answer: str
    confidence: str  # "high" | "medium" | "low" | "none"
    citations: list[Citation]
    follow_up_questions: list[str]
    guardrail_blocked: bool
    guardrail_reason: str | None
    retrieval_mode: str
    embedding_model: str
    generation_model: str
    retrieval_ms: float
    rerank_ms: float
    generation_ms: float
    total_ms: float

    def to_dict(self) -> dict[str, Any]:
        return {
            "query": self.query,
            "answer": self.answer,
            "confidence": self.confidence,
            "citations": [c.to_dict() for c in self.citations],
            "followUpQuestions": self.follow_up_questions,
            "guardrailBlocked": self.guardrail_blocked,
            "guardrailReason": self.guardrail_reason,
            "retrievalMode": self.retrieval_mode,
            "embeddingModel": self.embedding_model,
            "generationModel": self.generation_model,
            "timingsMs": {
                "retrieval": round(self.retrieval_ms, 2),
                "rerank": round(self.rerank_ms, 2),
                "generation": round(self.generation_ms, 2),
                "total": round(self.total_ms, 2),
            },
        }
