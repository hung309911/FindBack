"""Hybrid Vector + Lexical (BM25) stores with Reciprocal Rank Fusion (RRF) & Geo-Temporal filtering.

Provides:
1. `InMemoryHybridStore`: Fast NumPy cosine + Okapi BM25 + RRF store for local dev, tests, and evals.
2. `PgVectorStore`: Production PostgreSQL + `pgvector` HNSW store wired to FindBack's Supabase RPCs.
"""

from __future__ import annotations

import math
import time
from collections import Counter
from dataclasses import dataclass
from typing import Protocol

import numpy as np

from .schemas import ItemDocument, RetrievalHit, SearchFilters
from .text_processing import haversine_km, tokenize


class VectorStore(Protocol):
    def upsert(
        self,
        item: ItemDocument,
        chunk_text: str,
        content_hash: str,
        embedding: np.ndarray,
        embedding_model: str,
    ) -> bool:
        ...

    def delete(self, item_id: str) -> None:
        ...

    def count(self) -> int:
        ...

    def hybrid_search(
        self,
        query_text: str,
        query_embedding: np.ndarray,
        filters: SearchFilters,
        top_k: int = 8,
        rrf_k: int = 60,
        dense_weight: float = 0.65,
        lexical_weight: float = 0.35,
        mode: str = "hybrid",
    ) -> list[RetrievalHit]:
        ...


@dataclass
class _IndexedEntry:
    item: ItemDocument
    chunk_text: str
    content_hash: str
    embedding: np.ndarray
    term_counts: Counter[str]
    doc_len: int


class InMemoryHybridStore:
    """In-memory hybrid index combining NumPy cosine similarity, Okapi BM25, and RRF."""

    def __init__(self, k1: float = 1.5, b: float = 0.75) -> None:
        self._entries: dict[str, _IndexedEntry] = {}
        self._k1 = k1
        self._b = b

    def upsert(
        self,
        item: ItemDocument,
        chunk_text: str,
        content_hash: str,
        embedding: np.ndarray,
        embedding_model: str = "local",
    ) -> bool:
        existing = self._entries.get(item.item_id)
        if (
            existing is not None
            and existing.content_hash == content_hash
            and existing.item.status == item.status
        ):
            return False

        terms = tokenize(chunk_text, remove_stopwords=True)
        self._entries[item.item_id] = _IndexedEntry(
            item=item,
            chunk_text=chunk_text,
            content_hash=content_hash,
            embedding=np.asarray(embedding, dtype=np.float32),
            term_counts=Counter(terms),
            doc_len=max(len(terms), 1),
        )
        return True

    def delete(self, item_id: str) -> None:
        self._entries.pop(item_id, None)

    def count(self) -> int:
        return len(self._entries)

    def _eligible_entries(
        self, filters: SearchFilters
    ) -> list[tuple[_IndexedEntry, float | None]]:
        now_ms = filters.reference_time_ms or int(time.time() * 1000)
        blocked = set(filters.blocked_user_ids)
        result: list[tuple[_IndexedEntry, float | None]] = []

        for entry in self._entries.values():
            it = entry.item
            if it.status not in {"ACTIVE", "MATCHED"}:
                continue
            if filters.item_type and it.item_type != filters.item_type.upper():
                continue
            if filters.category and filters.category != "All" and it.category != filters.category:
                continue
            if filters.exclude_owner_id and it.owner_id == filters.exclude_owner_id:
                continue
            if it.owner_id in blocked:
                continue
            if filters.days_window and filters.days_window > 0:
                cutoff_ms = now_ms - filters.days_window * 86_400_000
                if it.event_date_ms < cutoff_ms:
                    continue

            dist_km: float | None = None
            if filters.user_lat is not None and filters.user_lon is not None:
                dist_km = haversine_km(
                    filters.user_lat, filters.user_lon, it.latitude, it.longitude
                )
                if filters.radius_km is not None and filters.radius_km > 0:
                    if dist_km > filters.radius_km:
                        continue

            result.append((entry, dist_km))
        return result

    def _bm25_scores(
        self, query_terms: list[str], candidates: list[_IndexedEntry]
    ) -> dict[str, float]:
        if not query_terms or not candidates:
            return {}
        n_docs = len(candidates)
        avg_dl = sum(e.doc_len for e in candidates) / max(n_docs, 1)

        doc_freq: Counter[str] = Counter()
        unique_q = set(query_terms)
        for entry in candidates:
            for term in unique_q:
                if entry.term_counts.get(term, 0) > 0:
                    doc_freq[term] += 1

        raw_scores: dict[str, float] = {}
        for entry in candidates:
            score = 0.0
            for term in unique_q:
                tf = entry.term_counts.get(term, 0)
                if tf == 0:
                    continue
                df = doc_freq[term]
                idf = math.log(1.0 + (n_docs - df + 0.5) / (df + 0.5))
                denom = tf + self._k1 * (1.0 - self._b + self._b * (entry.doc_len / avg_dl))
                score += idf * ((tf * (self._k1 + 1.0)) / denom)
            if score > 0.0:
                raw_scores[entry.item.item_id] = score

        # Smooth saturation calibration into [0, 1) rather than batch-max inflation
        return {k: v / (v + 2.5) for k, v in raw_scores.items()}

    def hybrid_search(
        self,
        query_text: str,
        query_embedding: np.ndarray,
        filters: SearchFilters,
        top_k: int = 8,
        rrf_k: int = 60,
        dense_weight: float = 0.65,
        lexical_weight: float = 0.35,
        mode: str = "hybrid",
    ) -> list[RetrievalHit]:
        eligible = self._eligible_entries(filters)
        if not eligible:
            return []

        entries = [e for e, _ in eligible]
        dist_map = {e.item.item_id: d for e, d in eligible}

        # 1. Dense cosine similarity
        matrix = np.vstack([e.embedding for e in entries])
        q_vec = np.asarray(query_embedding, dtype=np.float32)
        cosine_vals = matrix @ q_vec
        dense_scores = {
            entries[i].item.item_id: max(0.0, float(cosine_vals[i]))
            for i in range(len(entries))
        }

        # 2. Okapi BM25 lexical similarity
        query_terms = tokenize(query_text, remove_stopwords=True)
        lexical_scores = self._bm25_scores(query_terms, entries)

        # Rank pools
        pool_size = max(top_k * 4, 24)
        dense_order = sorted(
            (eid for eid, sc in dense_scores.items() if sc > 0.0),
            key=lambda eid: dense_scores[eid],
            reverse=True,
        )[:pool_size]
        lexical_order = sorted(
            (eid for eid, sc in lexical_scores.items() if sc > 0.0),
            key=lambda eid: lexical_scores[eid],
            reverse=True,
        )[:pool_size]

        dense_rank = {eid: rank for rank, eid in enumerate(dense_order, start=1)}
        lexical_rank = {eid: rank for rank, eid in enumerate(lexical_order, start=1)}

        if mode == "dense":
            candidate_ids = set(dense_order)
        elif mode == "bm25":
            candidate_ids = set(lexical_order)
        else:
            candidate_ids = set(dense_order) | set(lexical_order)

        entry_map = {e.item.item_id: e for e in entries}
        hits: list[RetrievalHit] = []
        for eid in candidate_ids:
            entry = entry_map[eid]
            d_score = dense_scores.get(eid, 0.0)
            l_score = lexical_scores.get(eid, 0.0)

            if mode == "dense":
                fused = d_score
            elif mode == "bm25":
                fused = l_score
            else:
                fused = 0.0
                if eid in dense_rank:
                    fused += dense_weight / (rrf_k + dense_rank[eid])
                if eid in lexical_rank:
                    fused += lexical_weight / (rrf_k + lexical_rank[eid])

            hits.append(
                RetrievalHit(
                    item=entry.item,
                    chunk_text=entry.chunk_text,
                    dense_score=d_score,
                    lexical_score=l_score,
                    rrf_score=fused,
                    rerank_score=fused,
                    distance_km=dist_map[eid],
                )
            )

        hits.sort(key=lambda h: (h.rrf_score, h.dense_score, h.lexical_score), reverse=True)
        return hits[:top_k]


class PgVectorStore:
    """PostgreSQL + pgvector production store delegating to FindBack SQL RPCs."""

    def __init__(self, database_url: str) -> None:
        if not database_url:
            raise ValueError("DATABASE_URL is required for PgVectorStore.")
        self._database_url = database_url

    @staticmethod
    def _vec_literal(embedding: np.ndarray) -> str:
        return "[" + ",".join(f"{float(v):.6f}" for v in embedding) + "]"

    def upsert(
        self,
        item: ItemDocument,
        chunk_text: str,
        content_hash: str,
        embedding: np.ndarray,
        embedding_model: str = "gemini-embedding-2",
    ) -> bool:
        import psycopg  # type: ignore[import-untyped]

        with psycopg.connect(self._database_url) as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    select public.findback_upsert_item_embedding(
                        %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s::extensions.vector
                    )
                    """,
                    (
                        item.item_id,
                        item.owner_id,
                        item.item_type,
                        item.category,
                        item.status,
                        item.title,
                        item.location_name,
                        item.latitude,
                        item.longitude,
                        item.event_date_ms,
                        chunk_text,
                        content_hash,
                        embedding_model,
                        self._vec_literal(embedding),
                    ),
                )
            conn.commit()
        return True

    def delete(self, item_id: str) -> None:
        import psycopg  # type: ignore[import-untyped]

        with psycopg.connect(self._database_url) as conn:
            with conn.cursor() as cur:
                cur.execute("delete from public.item_embeddings where item_id = %s", (item_id,))
            conn.commit()

    def count(self) -> int:
        import psycopg  # type: ignore[import-untyped]

        with psycopg.connect(self._database_url) as conn:
            with conn.cursor() as cur:
                cur.execute("select count(*) from public.item_embeddings")
                row = cur.fetchone()
                return int(row[0]) if row else 0

    def hybrid_search(
        self,
        query_text: str,
        query_embedding: np.ndarray,
        filters: SearchFilters,
        top_k: int = 8,
        rrf_k: int = 60,
        dense_weight: float = 0.65,
        lexical_weight: float = 0.35,
        mode: str = "hybrid",
    ) -> list[RetrievalHit]:
        import psycopg  # type: ignore[import-untyped]

        eff_dense = 1.0 if mode == "dense" else (0.0 if mode == "bm25" else dense_weight)
        eff_lex = 0.0 if mode == "dense" else (1.0 if mode == "bm25" else lexical_weight)

        with psycopg.connect(self._database_url) as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    select
                        item_id, owner_id, item_type, category, status, title,
                        location_name, latitude, longitude, event_date_ms,
                        chunk_text, dense_score, lexical_score, rrf_score, distance_km
                    from public.findback_hybrid_search(
                        %s, %s::extensions.vector, null, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s
                    )
                    """,
                    (
                        query_text,
                        self._vec_literal(query_embedding),
                        filters.item_type,
                        filters.category,
                        filters.user_lat,
                        filters.user_lon,
                        filters.radius_km,
                        filters.days_window,
                        filters.exclude_owner_id,
                        top_k,
                        rrf_k,
                        eff_dense,
                        eff_lex,
                    ),
                )
                rows = cur.fetchall()

        hits: list[RetrievalHit] = []
        for r in rows:
            item = ItemDocument(
                item_id=r[0],
                owner_id=r[1],
                item_type=r[2],
                category=r[3],
                status=r[4],
                title=r[5],
                location_name=r[6],
                latitude=float(r[7]),
                longitude=float(r[8]),
                event_date_ms=int(r[9]),
                description="",
            )
            hits.append(
                RetrievalHit(
                    item=item,
                    chunk_text=r[10],
                    dense_score=float(r[11]),
                    lexical_score=float(r[12]),
                    rrf_score=float(r[13]),
                    rerank_score=float(r[13]),
                    distance_km=float(r[14]) if r[14] is not None else None,
                )
            )
        return hits
