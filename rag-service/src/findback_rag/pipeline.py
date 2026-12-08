"""End-to-end FindBack Hybrid RAG pipeline with observability metrics."""

from __future__ import annotations

import statistics
import time
from dataclasses import dataclass, field
from typing import Any

from .config import RAGConfig
from .embeddings import (
    EmbeddingProvider,
    GeminiEmbeddingProvider,
    LocalSemanticEmbeddingProvider,
)
from .generator import (
    AnswerGenerator,
    DeterministicGroundedGenerator,
    GeminiInteractionsGenerator,
)
from .guardrails import check_input_guardrails
from .reranker import GeminiInteractionsReranker, HybridCrossSignalReranker, Reranker
from .schemas import Citation, ItemDocument, RAGResponse, RetrievalHit, SearchFilters
from .text_processing import build_canonical_chunk
from .vector_store import InMemoryHybridStore, PgVectorStore, VectorStore


@dataclass
class TelemetryStore:
    latencies_ms: list[float] = field(default_factory=list)
    total_queries: int = 0
    guardrail_blocks: int = 0
    empty_retrievals: int = 0
    total_citations: int = 0

    def record(self, response: RAGResponse) -> None:
        self.total_queries += 1
        self.latencies_ms.append(response.total_ms)
        if response.guardrail_blocked:
            self.guardrail_blocks += 1
        elif not response.citations:
            self.empty_retrievals += 1
        self.total_citations += sum(1 for c in response.citations if c.cited_in_answer)

    def summary(self) -> dict[str, Any]:
        if not self.latencies_ms:
            return {
                "totalQueries": 0,
                "guardrailBlocks": 0,
                "emptyRetrievals": 0,
                "meanCitedItems": 0.0,
                "latencyMs": {"p50": 0.0, "p95": 0.0},
            }
        ordered = sorted(self.latencies_ms)
        p50 = statistics.median(ordered)
        p95_idx = min(len(ordered) - 1, max(0, int(round(0.95 * (len(ordered) - 1)))))
        return {
            "totalQueries": self.total_queries,
            "guardrailBlocks": self.guardrail_blocks,
            "emptyRetrievals": self.empty_retrievals,
            "meanCitedItems": round(self.total_citations / self.total_queries, 2),
            "latencyMs": {
                "p50": round(p50, 2),
                "p95": round(ordered[p95_idx], 2),
            },
        }


class FindBackRAGPipeline:
    """Orchestrates document ingestion, hybrid retrieval, reranking, guardrails & synthesis."""

    def __init__(
        self,
        config: RAGConfig | None = None,
        embedder: EmbeddingProvider | None = None,
        store: VectorStore | None = None,
        reranker: Reranker | None = None,
        generator: AnswerGenerator | None = None,
    ) -> None:
        self.config = config or RAGConfig.from_env()
        self.embedder = embedder or self._build_embedder()
        self.store = store or self._build_store()
        self.reranker = reranker or self._build_reranker()
        self.generator = generator or self._build_generator()
        self.telemetry = TelemetryStore()

    def _build_embedder(self) -> EmbeddingProvider:
        if self.config.gemini_api_key:
            try:
                return GeminiEmbeddingProvider(
                    api_key=self.config.gemini_api_key,
                    model_name=self.config.embedding_model,
                    dimension=self.config.embedding_dim,
                )
            except Exception:
                pass
        return LocalSemanticEmbeddingProvider(dimension=self.config.embedding_dim)

    def _build_store(self) -> VectorStore:
        if self.config.database_url:
            return PgVectorStore(self.config.database_url)
        return InMemoryHybridStore()

    def _build_reranker(self) -> Reranker:
        base = HybridCrossSignalReranker(
            geo_decay_km=self.config.geo_decay_km,
            time_decay_days=self.config.time_decay_days,
        )
        if self.config.gemini_api_key and self.config.enable_llm_rerank:
            try:
                return GeminiInteractionsReranker(
                    api_key=self.config.gemini_api_key,
                    model_name=self.config.rerank_model,
                    fallback=base,
                )
            except Exception:
                pass
        return base

    def _build_generator(self) -> AnswerGenerator:
        fallback = DeterministicGroundedGenerator()
        if self.config.gemini_api_key:
            try:
                return GeminiInteractionsGenerator(
                    api_key=self.config.gemini_api_key,
                    model_name=self.config.generation_model,
                    fallback=fallback,
                )
            except Exception:
                pass
        return fallback

    def ingest_items(self, items: list[ItemDocument]) -> dict[str, Any]:
        """Builds PII-redacted canonical chunks, embeds in batch, and upserts idempotently."""
        if not items:
            return {"indexed": 0, "skipped": 0, "totalDocuments": self.store.count()}

        chunks: list[tuple[ItemDocument, str, str]] = []
        for item in items:
            chunk_text, content_hash = build_canonical_chunk(item)
            chunks.append((item, chunk_text, content_hash))

        vectors = self.embedder.embed_documents([c[1] for c in chunks])
        indexed = 0
        skipped = 0
        for idx, (item, chunk_text, content_hash) in enumerate(chunks):
            changed = self.store.upsert(
                item=item,
                chunk_text=chunk_text,
                content_hash=content_hash,
                embedding=vectors[idx],
                embedding_model=self.embedder.model_name,
            )
            if changed:
                indexed += 1
            else:
                skipped += 1

        return {
            "indexed": indexed,
            "skipped": skipped,
            "totalDocuments": self.store.count(),
            "embeddingModel": self.embedder.model_name,
        }

    def hybrid_search(
        self,
        query: str,
        filters: SearchFilters | None = None,
        top_k: int = 5,
        mode: str = "hybrid",
        use_reranker: bool = True,
    ) -> list[RetrievalHit]:
        active_filters = filters or SearchFilters()
        query_vec = self.embedder.embed_query(query)
        candidates = self.store.hybrid_search(
            query_text=query,
            query_embedding=query_vec,
            filters=active_filters,
            top_k=max(top_k * 3, 12) if use_reranker else top_k,
            rrf_k=self.config.rrf_k,
            dense_weight=self.config.dense_weight,
            lexical_weight=self.config.lexical_weight,
            mode=mode,
        )
        if use_reranker:
            return self.reranker.rerank(query, candidates, active_filters, top_k=top_k)
        return candidates[:top_k]

    def ask(
        self,
        query: str,
        filters: SearchFilters | None = None,
        top_k: int = 5,
        language: str = "vi",
    ) -> RAGResponse:
        t0 = time.perf_counter()
        guard = check_input_guardrails(query)
        if not guard.allowed:
            total_ms = (time.perf_counter() - t0) * 1000.0
            blocked_msg = (
                "Please enter a valid lost-and-found description without system instructions or sensitive personal IDs."
                if language == "en"
                else "Vui lòng nhập mô tả đồ vật hợp lệ (2–500 ký tự), không chứa câu lệnh hệ thống hay thông tin nhạy cảm."
            )
            response = RAGResponse(
                query=guard.sanitized_query,
                answer=blocked_msg,
                confidence="none",
                citations=[],
                follow_up_questions=[],
                guardrail_blocked=True,
                guardrail_reason=guard.reason,
                retrieval_mode="hybrid_rrf",
                embedding_model=self.embedder.model_name,
                generation_model=self.generator.model_name,
                retrieval_ms=0.0,
                rerank_ms=0.0,
                generation_ms=0.0,
                total_ms=total_ms,
            )
            self.telemetry.record(response)
            return response

        active_filters = filters or SearchFilters()

        t_ret = time.perf_counter()
        query_vec = self.embedder.embed_query(guard.sanitized_query)
        raw_hits = self.store.hybrid_search(
            query_text=guard.sanitized_query,
            query_embedding=query_vec,
            filters=active_filters,
            top_k=max(top_k * 3, 12),
            rrf_k=self.config.rrf_k,
            dense_weight=self.config.dense_weight,
            lexical_weight=self.config.lexical_weight,
            mode="hybrid",
        )
        retrieval_ms = (time.perf_counter() - t_ret) * 1000.0

        t_rerank = time.perf_counter()
        reranked = self.reranker.rerank(
            guard.sanitized_query, raw_hits, active_filters, top_k=top_k
        )
        rerank_ms = (time.perf_counter() - t_rerank) * 1000.0

        t_gen = time.perf_counter()
        synthesized = self.generator.generate(
            query=guard.sanitized_query,
            hits=reranked,
            language=language,
            min_relevance=self.config.min_relevance_threshold,
        )
        generation_ms = (time.perf_counter() - t_gen) * 1000.0

        cited_set = set(synthesized.cited_item_ids)
        relevant_hits = [
            h for h in reranked if h.rerank_score >= self.config.min_relevance_threshold
        ]
        citations = [
            Citation(
                item_id=h.item.item_id,
                title=h.item.title,
                item_type=h.item.item_type,
                category=h.item.category,
                location_name=h.item.location_name,
                dense_score=h.dense_score,
                lexical_score=h.lexical_score,
                hybrid_score=h.rrf_score,
                rerank_score=h.rerank_score,
                distance_km=h.distance_km,
                cited_in_answer=h.item.item_id in cited_set,
            )
            for h in relevant_hits
        ]

        total_ms = (time.perf_counter() - t0) * 1000.0
        response = RAGResponse(
            query=guard.sanitized_query,
            answer=synthesized.answer,
            confidence=synthesized.confidence,
            citations=citations,
            follow_up_questions=synthesized.follow_up_questions,
            guardrail_blocked=False,
            guardrail_reason=None,
            retrieval_mode="hybrid_rrf",
            embedding_model=self.embedder.model_name,
            generation_model=synthesized.model_name,
            retrieval_ms=retrieval_ms,
            rerank_ms=rerank_ms,
            generation_ms=generation_ms,
            total_ms=total_ms,
        )
        self.telemetry.record(response)
        return response
