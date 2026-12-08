"""Configuration for FindBack Hybrid RAG service."""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class RAGConfig:
    gemini_api_key: str = ""
    embedding_model: str = "gemini-embedding-2"
    generation_model: str = "gemini-4-hydrogen"
    rerank_model: str = "gemini-3.5-flash-lite"
    embedding_dim: int = 768
    database_url: str = ""
    rrf_k: int = 60
    dense_weight: float = 0.65
    lexical_weight: float = 0.35
    geo_decay_km: float = 10.0
    time_decay_days: float = 14.0
    min_relevance_threshold: float = 0.24
    enable_llm_rerank: bool = False

    @classmethod
    def from_env(cls) -> "RAGConfig":
        return cls(
            gemini_api_key=os.getenv("GEMINI_API_KEY", "").strip(),
            embedding_model=os.getenv("GEMINI_EMBEDDING_MODEL", "gemini-embedding-2").strip(),
            generation_model=os.getenv("GEMINI_GENERATION_MODEL", "gemini-4-hydrogen").strip(),
            rerank_model=os.getenv("GEMINI_RERANK_MODEL", "gemini-3.5-flash-lite").strip(),
            embedding_dim=int(os.getenv("EMBEDDING_DIM", "768")),
            database_url=os.getenv("DATABASE_URL", "").strip(),
            rrf_k=int(os.getenv("RRF_K", "60")),
            dense_weight=float(os.getenv("DENSE_WEIGHT", "0.65")),
            lexical_weight=float(os.getenv("LEXICAL_WEIGHT", "0.35")),
            geo_decay_km=float(os.getenv("GEO_DECAY_KM", "10.0")),
            time_decay_days=float(os.getenv("TIME_DECAY_DAYS", "14.0")),
            min_relevance_threshold=float(os.getenv("MIN_RELEVANCE_THRESHOLD", "0.24")),
            enable_llm_rerank=os.getenv("ENABLE_LLM_RERANK", "false").lower() == "true",
        )
