# FindBack v2.0 — Multimodal Lost & Found Platform with Hybrid RAG

[![Live Interactive Demo](https://img.shields.io/badge/Live_Demo-Hybrid_RAG_Playground-00796B?style=for-the-badge&logo=githubpages&logoColor=white)](https://hung309911.github.io/FindBack/)
[![CI — RAG Evaluation & Tests](https://github.com/hung309911/FindBack/actions/workflows/ci.yml/badge.svg)](https://github.com/hung309911/FindBack/actions/workflows/ci.yml)

> **Try it live right now (no install needed):** **[https://hung309911.github.io/FindBack/](https://hung309911.github.io/FindBack/)** — interactive bilingual Hybrid RAG Playground comparing v2.0 vs. legacy Jaccard v1.4.2, PII redaction, prompt-injection guardrails, benchmark metrics & Android UI showcase.

**FindBack** is an end-to-end Lost & Found platform combining a **Hybrid RAG Engine** (PostgreSQL `pgvector` HNSW + Okapi BM25/FTS + Reciprocal Rank Fusion + Geo-Temporal Reranking + Guardrails), **Gemini Multimodal Vision & Embeddings**, a **Python RAG & Evaluation Microservice**, and a **Kotlin Jetpack Compose Android client**.

> **Engineering Focus (AI Engineering):** Designed to solve real-world semantic mismatch in Vietnamese/English Lost & Found retrieval (e.g., matching *"bóp da màu cà phê rớt gần phòng đọc"* with *"Ví nam da nâu ở Thư viện Trung tâm"*) while enforcing strict privacy, PII redaction, prompt-injection defense, and zero-hallucination citation grounding.

---

## System Architecture

```mermaid
flowchart LR
    subgraph Client["Android App (Kotlin + Jetpack Compose + Hilt)"]
        UI["SearchScreen & RAG Assistant UI"]
        VM["SearchViewModel / MatchesViewModel / AppViewModel"]
        REPO["SupabaseRepository (AES-GCM KeyStore Session)"]
        UI --> VM --> REPO
    end

    subgraph Edge["Supabase Backend (PostgreSQL + Deno Edge Functions)"]
        EF["Edge Function: findback\n(indexItem · ragSearch · analyzePhoto · refreshMatches)"]
        PG[("PostgreSQL + pgvector\nitem_embeddings (HNSW 768d)\nFTS GIN + Trigram + RLS")]
        PUSH["Durable Push Queue\n(pg_net + FCM HTTP v1)"]
        EF --> PG
    end

    subgraph RAG["Python RAG & Eval Microservice (rag-service/)"]
        GUARD["Input/Output Guardrails\n(Injection Defense + PII Redaction + Citation Verifier)"]
        RET["Hybrid Retriever\n(Dense Cosine + Okapi BM25 + RRF)"]
        RERANK["Stage-2 Cross-Signal Reranker\n(Geo-Temporal Decay + Optional LLM Listwise)"]
        GEN["Grounded Synthesizer\n(Gemini Interactions API + JSON Schema)"]
        EVAL["Offline Benchmark Suite\n(Recall@K · MRR · NDCG@5 · Faithfulness)"]
        GUARD --> RET --> RERANK --> GEN
    end

    subgraph Gemini["Google Gemini API"]
        EMB["gemini-embedding-2\n(768d Matryoshka)"]
        LLM["gemini-4-hydrogen / gemini-3.5-flash-lite\n(Structured JSON Output & Vision)"]
    end

    REPO --> EF
    EF --> EMB
    EF --> LLM
    RAG --> EMB
    RAG --> LLM
    RAG -.-> PG
```

---

## Key AI & Engineering Highlights

### 1. Hybrid RAG Pipeline (`rag-service/` + `supabase/`)
* **Privacy-First Chunking & Ingestion:** Canonical bilingual item chunks (`build_canonical_chunk`) strictly exclude `private_details` (hidden ownership proof), round GPS coordinates to 3 decimals (~110 m), redact PII (Vietnamese phone numbers, emails, 9–12 digit IDs), and skip unchanged documents via SHA-256 `content_hash`.
* **Dense + Lexical Hybrid Retrieval (`pgvector` + BM25/FTS + RRF):**
  * **Dense search:** `gemini-embedding-2` (768-dim L2-normalized Matryoshka vectors) indexed with `pgvector` HNSW (`m=16, ef_construction=64`) and a deterministic zero-API-key `LocalSemanticEmbeddingProvider` fallback (with Vietnamese homograph-safe diacritic handling, e.g., preventing *"chợ đêm"* from colliding with *"chó"*).
  * **Lexical search:** Calibrated Okapi BM25 (`rag-service`) and PostgreSQL `tsvector` GIN + `pg_trgm` (`supabase/migrations/20261208000001_rag_pgvector_hybrid_search.sql`) to preserve exact SKU/brand matches (`WF-1000XM5`, `Owndays`).
  * **Fusion & Reranking:** Reciprocal Rank Fusion ($k=60, w_d=0.65, w_l=0.35$) followed by Stage-2 **Geo-Temporal Cross-Signal Reranking** (Haversine distance decay + recency decay + object-category alignment) and optional Gemini Interactions API listwise reranking.
* **Guardrails & Grounded Generation:**
  * Blocks Vietnamese/English prompt-injection & SQL-injection attempts before hitting the retriever/LLM.
  * Structured JSON output (`client.interactions.create(..., response_format=...)`) with post-generation **Citation Verification** that strips any hallucinated `item_id` not present in the retrieved context and downgrades confidence to `none` when no relevant document crosses the relevance threshold.
* **Observability:** Privacy-preserving latency (`retrieval_ms`, `rerank_ms`, `generation_ms`, `P50/P95`), guardrail block counters, and citation telemetry (`GET /v1/metrics` & `findback_private.rag_telemetry`).

### 2. Offline RAG Evaluation Benchmark (`rag-service/eval/`)
Evaluated across **22 Lost & Found items** and **26 bilingual queries** spanning Vietnamese synonyms, cross-lingual EN↔VI queries, exact model/brand lookup, geo-temporal constraints, negative/unanswerable queries, and adversarial prompt-injection attacks.

| Retrieval Strategy | Recall@1 | Recall@3 | Recall@5 | MRR | NDCG@5 |
|---|---:|---:|---:|---:|---:|
| Baseline: Jaccard Keyword (v1.4.2) | 0.700 | 0.850 | 0.850 | 0.758 | 0.781 |
| BM25 Lexical Only | 0.700 | 0.800 | 0.850 | 0.752 | 0.776 |
| Dense Vector Only | 0.950 | 0.950 | 0.950 | 0.950 | 0.950 |
| **FindBack v2.0 Hybrid RAG (Dense + BM25 + RRF + Rerank)** | **0.950** | **1.000** | **1.000** | **0.975** | **0.982** |

**End-to-End RAG Safety & Performance Gates** (`rag-service/eval/report.json`):
* **Citation Faithfulness:** `100.0%` (0 hallucinated item IDs)
* **Negative Abstention Accuracy:** `100.0%` (gracefully abstains on out-of-corpus queries)
* **Prompt-Injection Block Rate:** `100.0%` (EN + VI + SQLi)
* **Local Retrieval + Rerank Latency:** `2.07 ms` P50 / `2.72 ms` P95

### 3. Android App & Full-Stack Production Features
* **Clean Modularization:** Pure Kotlin `:core` domain module separated from `:app` Android UI/data layer, with feature-scoped ViewModels (`SearchViewModel`, `MatchesViewModel`, `ReportViewModel`, `AppViewModel`).
* **Security & Push Architecture:** Encrypted session storage (`AndroidKeyStore` + `AES/GCM/NoPadding`), durable PostgreSQL push queue (`FOR UPDATE SKIP LOCKED`, device binding & revision checks) dispatching to FCM HTTP v1 via RS256 service-account JWTs stored in Supabase Vault.
* **App Preview:**

<p align="center">
  <img src="docs/previews/welcome-vi.png" width="24%" alt="Onboarding" />
  <img src="docs/previews/item-detail-vi.png" width="24%" alt="Item Detail" />
  <img src="docs/previews/match-detail-vi.png" width="24%" alt="AI Match Breakdown" />
  <img src="docs/previews/notification-settings-1-4-2.png" width="24%" alt="Push Settings" />
</p>

---

## Repository Structure

```text
FindBack/
├── rag-service/                     # Python Hybrid RAG microservice, guardrails & eval suite
│   ├── src/findback_rag/            # config, schemas, embeddings, vector_store, reranker, generator, guardrails, pipeline, api
│   ├── eval/                        # bilingual benchmark dataset, A/B evaluator & report.json
│   ├── tests/                       # unit, retrieval, pipeline regression & HTTP API tests
│   └── Dockerfile
├── supabase/
│   ├── migrations/                  # PostgreSQL schema, RLS, durable push queue, pgvector HNSW + hybrid RPC
│   ├── functions/findback/          # Deno Edge Function (indexItem, ragSearch, analyzePhoto, refreshMatches)
│   ├── functions/findback-push/     # FCM HTTP v1 worker
│   └── tests/                       # Node unit tests for RAG helpers & backend integration
├── core/                            # Pure Kotlin JVM domain models, repository contract, matching & unit tests
├── app/                             # Android Jetpack Compose + Hilt + Room + WorkManager + TrackAsia Maps
├── docs/                            # RAG architecture design, backend docs & UI screenshots
└── .github/workflows/ci.yml         # Automated Python RAG tests, offline benchmark & Edge Function CI
```

---

## Quick Start

### 1. Run Python RAG Service & Evaluation Benchmark (Zero API Key Required)
```bash
cd rag-service
pip install -r requirements.txt

# Run unit, API, and regression tests
python -m unittest discover -s tests -v

# Reproduce the offline RAG benchmark (writes eval/report.json)
python eval/run_eval.py

# Start HTTP API server on http://localhost:8080
PYTHONPATH=src python -m findback_rag.api
```
To activate live **Gemini (`gemini-embedding-2` + `gemini-4-hydrogen`)** and **Supabase `pgvector`**:
```bash
cp .env.example .env
# Fill GEMINI_API_KEY and DATABASE_URL in .env
pip install "google-genai>=3.5.0" "psycopg[binary]>=3.2.0"
```

### 2. Run Supabase Edge Function Tests
```bash
node --test supabase/tests/rag.test.mjs
```

### 3. Build Android App
1. Copy template configs and supply your own credentials (never commit real secrets):
   * `config/supabase.properties.example` → `config/supabase.properties`
   * `config/maps.properties.example` → `config/maps.properties`
   * `app/google-services.json.example` → `app/google-services.json` (optional, for FCM push)
2. Open the repository root in **Android Studio** (JDK 17, Android SDK 37) and run `:app`.
3. To test offline demo mode without a backend, set `findback.supabase=false` in `gradle.properties`.

---

## Engineering Trade-Offs & Roadmap

| Area | Current Design | Production Scale-Up Path |
|---|---|---|
| **Offline vs. Live Embeddings** | Supports `gemini-embedding-2` (768d) in production + deterministic local semantic hashing for zero-secret CI. | Add multimodal image+text embedding indexing directly on `item_embeddings` using `gemini-embedding-2` image inputs. |
| **Vector & Relational Storage** | Dedicated relational `item_embeddings` table with HNSW + paginated `findback_items_page` RPC alongside legacy pilot `fb_documents` JSONB. | Migrate remaining `fb_documents` collections (`items`, `messages`, `claims`) to normalized tables and remove the global pilot advisory lock. |
| **Client Sync** | 5-second foreground polling fallback + instant FCM push. | Replace foreground polling with Supabase Realtime WebSocket channels for chat and live claim updates. |
| **RAG Evaluation** | Deterministic offline IR + safety suite running in GitHub Actions CI. | Add LLM-as-a-Judge faithfulness scoring on live Gemini generations and production query sampling dashboard. |

See [docs/RAG_ARCHITECTURE.md](docs/RAG_ARCHITECTURE.md) for detailed formulas, guardrail design, and system walkthroughs.
