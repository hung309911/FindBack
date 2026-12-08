# FindBack Hybrid RAG Architecture & Design Notes

This document details the Retrieval-Augmented Generation (RAG) architecture introduced in **FindBack v2.0**, covering data privacy, hybrid indexing, reranking, safety guardrails, and offline evaluation.

## 1. Why Hybrid RAG for Lost & Found?

Legacy FindBack (v1.4.2) relied on token-level Jaccard similarity (`AIMatchingService.kt`, `matching.js`). In practice, Lost & Found reports in Vietnamese and English suffer from severe lexical mismatch:

* **Synonyms & colloquial phrasing:** *"bóp da màu cà phê"* vs. *"ví nam da nâu"*; *"máy tính xách tay"* vs. *"MacBook Air"*.
* **Cross-lingual reports:** International students or travelers posting in English while finders post in Vietnamese.
* **Exact identifiers:** Model numbers and brands (`WF-1000XM5`, `Owndays`, `Herschel`) where pure dense embeddings can under-weight exact alphanumeric strings.
* **Spatiotemporal relevance:** Two black wallets found in District 1 vs. Thu Duc require Haversine distance and recency signals to rank accurately.

Hybrid RAG solves all four by combining **Dense Semantic Embeddings** + **Lexical BM25/FTS** + **Reciprocal Rank Fusion (RRF)** + **Geo-Temporal Cross-Signal Reranking**.

---

## 2. Ingestion & Data Minimization

Before any item enters the vector store (`public.item_embeddings` or `InMemoryHybridStore`):

1. **Strict Field Allow-List:** Only public attributes (`type`, `title`, `category`, `brand`, `color`, `locationName`, `description`) are concatenated into a canonical chunk. `private_details` (hidden serial numbers, unique scratches used for ownership verification) is **never** embedded or passed to an LLM.
2. **Coarse Geolocation:** Latitude/longitude are rounded to 3 decimal places (~110 m).
3. **PII Redaction:** Regex scrubbers replace Vietnamese phone numbers (`+84`/`0[35789]...`), email addresses, and 9–12 digit IDs/CCCD with `[PHONE_REDACTED]`, `[EMAIL_REDACTED]`, and `[ID_REDACTED]`.
4. **Idempotent Indexing:** Each chunk produces a SHA-256 `content_hash`. Re-ingestion skips re-embedding when neither content nor status changed.

---

## 3. Two-Stage Retrieval & Reranking

### Stage 1: Hybrid Candidate Retrieval (RRF)
Given a sanitized query $q$:
1. **Metadata Pre-Filtering:** Filters by `status IN ('ACTIVE', 'MATCHED')`, optional `item_type` (`LOST`/`FOUND`), `category`, `days_window`, `radius_km` (Haversine), `exclude_owner_id`, and mutual `blocked` status.
2. **Dense Vector Search:** Embeds $q$ with `gemini-embedding-2` (Matryoshka `768` dimensions, `RETRIEVAL_QUERY` task type, L2-normalized) and queries the PostgreSQL `pgvector` HNSW index (`vector_cosine_ops`, `m=16, ef_construction=64`).
3. **Lexical Search:** Runs calibrated Okapi BM25 (`k1=1.5, b=0.75`, saturation $s / (s + 2.5)$) in Python or `ts_rank_cd` + `pg_trgm` similarity in PostgreSQL.
4. **Reciprocal Rank Fusion:**
   $$\text{RRF}(d) = \frac{w_d}{k + r_{\text{dense}}(d)} + \frac{w_l}{k + r_{\text{lexical}}(d)}, \quad k = 60,\; w_d = 0.65,\; w_l = 0.35$$

### Stage 2: Cross-Signal & Optional LLM Reranking
* Combines dense cosine similarity, calibrated lexical score, domain concept overlap (with Vietnamese diacritic-aware homograph guards so *"chợ đêm"* never collides with *"chó"*), and exponential geo-temporal decay:
  $$\text{geo\_bonus} = \exp(-d_{\text{km}} / 10.0), \quad \text{time\_bonus} = \exp(-\Delta t_{\text{days}} / 14.0)$$
* Optionally applies listwise LLM reranking (`gemini-3.5-flash-lite` via `google-genai` Interactions API) with automatic fallback to the deterministic reranker on timeout/quota errors.

---

## 4. Guardrails & Grounded Synthesis

1. **Input Guardrails (`guardrails.py` / `rag.js`):** Rejects empty/oversized queries and blocks bilingual prompt-injection, jailbreak, and SQL-injection patterns prior to retrieval.
2. **Structured Output Synthesis:** Calls `gemini-4-hydrogen` (`client.interactions.create` with JSON Schema `response_format` and `store=False`) or `gemini-3.5-flash-lite` in the Edge Function, treating both user queries and retrieved descriptions strictly as untrusted data.
3. **Post-Generation Citation Verifier:**
   * Intersects `cited_item_ids` against the retrieved candidate set — any hallucinated ID is stripped.
   * Downgrades `confidence` to `"none"` if no retrieved candidate passes `min_relevance_threshold = 0.24`, ensuring **100% negative abstention** on out-of-corpus queries.
   * Appends an ownership-verification safety disclaimer whenever items are suggested.

---

## 5. Offline Evaluation & Regression Gating

Run `python rag-service/eval/run_eval.py` (also enforced in `.github/workflows/ci.yml`):

* **IR Metrics:** Recall@1, Recall@3, Recall@5, MRR, NDCG@5 across synonym, cross-lingual, exact-lexical, and geo-temporal queries.
* **Safety Gates (`test_pipeline.py`):**
  * Hybrid RAG must strictly exceed legacy Jaccard baseline on `Recall@1` and `MRR`.
  * `Citation Faithfulness == 1.0`, `Prompt Injection Block Rate == 1.0`, `Negative Abstention Accuracy >= 0.99`.
