"""FindBack Hybrid RAG engine: embeddings, hybrid retrieval, reranking, guardrails & evaluation."""

from .config import RAGConfig
from .pipeline import FindBackRAGPipeline
from .schemas import Citation, ItemDocument, RAGResponse, RetrievalHit, SearchFilters

__all__ = [
    "Citation",
    "FindBackRAGPipeline",
    "ItemDocument",
    "RAGConfig",
    "RAGResponse",
    "RetrievalHit",
    "SearchFilters",
]
