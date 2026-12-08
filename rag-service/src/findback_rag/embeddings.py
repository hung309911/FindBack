"""Embedding providers for FindBack RAG.

Supports:
1. `GeminiEmbeddingProvider`: Live cloud embeddings via `google-genai` SDK
   using `gemini-embedding-2` (768-dim Matryoshka L2-normalized vectors).
2. `LocalSemanticEmbeddingProvider`: Deterministic zero-API-key dense embeddings
   combining bilingual domain semantic concepts, word tokens, and character n-grams
   for fast local development, unit tests, and reproducible CI benchmarks.
"""

from __future__ import annotations

import hashlib
from typing import Protocol

import numpy as np

from .text_processing import extract_concepts, normalize_vi, tokenize


class EmbeddingProvider(Protocol):
    model_name: str
    dimension: int

    def embed_documents(self, texts: list[str]) -> np.ndarray:
        """Returns an (N, D) float32 L2-normalized embedding matrix."""
        ...

    def embed_query(self, text: str) -> np.ndarray:
        """Returns a (D,) float32 L2-normalized query embedding vector."""
        ...


def l2_normalize_matrix(vectors: np.ndarray) -> np.ndarray:
    arr = np.asarray(vectors, dtype=np.float32)
    if arr.ndim == 1:
        norm = float(np.linalg.norm(arr))
        return arr / norm if norm > 1e-12 else arr
    norms = np.linalg.norm(arr, axis=1, keepdims=True)
    norms = np.where(norms > 1e-12, norms, 1.0)
    return arr / norms


class LocalSemanticEmbeddingProvider:
    """Deterministic local semantic embedding model (768-dim signed feature hashing).

    Encodes three weighted feature spaces into a unified L2-normalized vector:
    - Bilingual Vietnamese/English Lost & Found semantic concepts (weight 2.5)
    - Normalized word unigrams & bigrams (weight 1.2)
    - Character 3-grams for typo tolerance (weight 0.35)
    """

    def __init__(self, dimension: int = 768) -> None:
        self.dimension = dimension
        self.model_name = "local-semantic-hash-768"

    def _hash_feature(self, feature: str) -> tuple[int, float]:
        digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
        raw = int.from_bytes(digest, "little")
        idx = raw % self.dimension
        sign = 1.0 if ((raw >> 31) & 1) == 0 else -1.0
        return idx, sign

    def _encode_single(self, text: str) -> np.ndarray:
        vec = np.zeros(self.dimension, dtype=np.float32)
        concepts = extract_concepts(text)
        terms = tokenize(text, remove_stopwords=True)
        norm = normalize_vi(text)

        for concept in concepts:
            idx, sign = self._hash_feature(f"c:{concept}")
            # Object-type concepts carry higher semantic weight than modifier attributes
            weight = 3.8 if concept.startswith("obj_") else 2.2
            vec[idx] += sign * weight

        for term in terms:
            idx, sign = self._hash_feature(f"w:{term}")
            vec[idx] += sign * 0.9
            if len(term) >= 4:
                for i in range(len(term) - 2):
                    gram = term[i : i + 3]
                    g_idx, g_sign = self._hash_feature(f"g3:{gram}")
                    vec[g_idx] += g_sign * 0.20

        for i in range(len(terms) - 1):
            bi_idx, bi_sign = self._hash_feature(f"bi:{terms[i]}_{terms[i + 1]}")
            vec[bi_idx] += bi_sign * 0.6

        # Fallback if all terms were stopwords
        if not np.any(vec) and norm.strip():
            idx, sign = self._hash_feature(f"raw:{norm.strip()}")
            vec[idx] += sign

        return l2_normalize_matrix(vec)

    def embed_documents(self, texts: list[str]) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dimension), dtype=np.float32)
        rows = [self._encode_single(t) for t in texts]
        return np.vstack(rows).astype(np.float32)

    def embed_query(self, text: str) -> np.ndarray:
        return self._encode_single(text)


class GeminiEmbeddingProvider:
    """Live Gemini embeddings using the official `google-genai` SDK (`gemini-embedding-2`)."""

    def __init__(
        self,
        api_key: str,
        model_name: str = "gemini-embedding-2",
        dimension: int = 768,
        batch_size: int = 32,
    ) -> None:
        from google import genai  # type: ignore[import-untyped]
        from google.genai import types  # type: ignore[import-untyped]

        if not api_key:
            raise ValueError("GEMINI_API_KEY is required for GeminiEmbeddingProvider.")
        self._client = genai.Client(api_key=api_key)
        self._types = types
        self.model_name = model_name
        self.dimension = dimension
        self.batch_size = batch_size

    def _embed_batch(self, texts: list[str], task_type: str) -> np.ndarray:
        all_vectors: list[list[float]] = []
        for start in range(0, len(texts), self.batch_size):
            batch = texts[start : start + self.batch_size]
            response = self._client.models.embed_content(
                model=self.model_name,
                contents=batch,
                config=self._types.EmbedContentConfig(
                    task_type=task_type,
                    output_dimensionality=self.dimension,
                ),
            )
            for emb in response.embeddings:
                all_vectors.append(list(emb.values))
        return l2_normalize_matrix(np.asarray(all_vectors, dtype=np.float32))

    def embed_documents(self, texts: list[str]) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dimension), dtype=np.float32)
        return self._embed_batch(texts, task_type="RETRIEVAL_DOCUMENT")

    def embed_query(self, text: str) -> np.ndarray:
        return self._embed_batch([text], task_type="RETRIEVAL_QUERY")[0]
