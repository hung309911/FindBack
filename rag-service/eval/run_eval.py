"""Offline RAG Evaluation Suite for FindBack.

Compares 4 retrieval architectures on a bilingual (VI + EN) Lost & Found benchmark:
1. Baseline: Jaccard Keyword Matcher (FindBack v1.4.2)
2. BM25 Lexical Retrieval Only
3. Dense Semantic Vector Retrieval Only
4. FindBack v2.0 Hybrid RAG (Dense + BM25 + RRF + Geo-Temporal Reranking + Guardrails)

Outputs metrics (Recall@1/3/5, MRR, NDCG@5, Citation Faithfulness, Negative Abstention,
Adversarial Block Rate, Latency P50/P95) to stdout and `eval/report.json`.
"""

from __future__ import annotations

import json
import math
import statistics
import sys
import time
from pathlib import Path
from typing import Any

# Allow running directly via `python eval/run_eval.py`
SERVICE_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SERVICE_ROOT / "src"))

from findback_rag.config import RAGConfig
from findback_rag.pipeline import FindBackRAGPipeline
from findback_rag.schemas import ItemDocument, SearchFilters
from findback_rag.text_processing import build_canonical_chunk, haversine_km, tokenize


def jaccard_baseline(
    query: str,
    items: list[ItemDocument],
    filters: SearchFilters,
    top_k: int = 5,
) -> list[str]:
    """Reproduces FindBack v1.4.2 token Jaccard similarity search."""
    q_tokens = set(tokenize(query, remove_stopwords=True))
    now_ms = filters.reference_time_ms or int(time.time() * 1000)
    scored: list[tuple[float, str]] = []

    for item in items:
        if item.status not in {"ACTIVE", "MATCHED"}:
            continue
        if filters.item_type and item.item_type != filters.item_type:
            continue
        if filters.days_window and item.event_date_ms < now_ms - filters.days_window * 86_400_000:
            continue
        if (
            filters.user_lat is not None
            and filters.user_lon is not None
            and filters.radius_km is not None
        ):
            if haversine_km(filters.user_lat, filters.user_lon, item.latitude, item.longitude) > filters.radius_km:
                continue

        chunk, _ = build_canonical_chunk(item)
        d_tokens = set(tokenize(chunk, remove_stopwords=True))
        if not q_tokens or not d_tokens:
            continue
        overlap = len(q_tokens & d_tokens)
        if overlap == 0:
            continue
        sim = overlap / len(q_tokens | d_tokens)
        scored.append((sim, item.item_id))

    scored.sort(key=lambda x: x[0], reverse=True)
    return [item_id for _, item_id in scored[:top_k]]


def compute_ir_metrics(
    ranked_lists: list[list[str]],
    ground_truths: list[set[str]],
) -> dict[str, float]:
    n = len(ranked_lists)
    if n == 0:
        return {"recall_at_1": 0.0, "recall_at_3": 0.0, "recall_at_5": 0.0, "mrr": 0.0, "ndcg_at_5": 0.0}

    r1 = r3 = r5 = mrr = ndcg5 = 0.0
    for preds, truth in zip(ranked_lists, ground_truths):
        if not truth:
            continue
        hits_1 = sum(1 for p in preds[:1] if p in truth)
        hits_3 = sum(1 for p in preds[:3] if p in truth)
        hits_5 = sum(1 for p in preds[:5] if p in truth)
        r1 += hits_1 / len(truth)
        r3 += hits_3 / len(truth)
        r5 += hits_5 / len(truth)

        rr = 0.0
        for rank, p in enumerate(preds[:10], start=1):
            if p in truth:
                rr = 1.0 / rank
                break
        mrr += rr

        dcg = sum(
            1.0 / math.log2(rank + 1)
            for rank, p in enumerate(preds[:5], start=1)
            if p in truth
        )
        ideal_k = min(len(truth), 5)
        idcg = sum(1.0 / math.log2(rank + 1) for rank in range(1, ideal_k + 1))
        ndcg5 += dcg / idcg if idcg > 0 else 0.0

    return {
        "recall_at_1": round(r1 / n, 4),
        "recall_at_3": round(r3 / n, 4),
        "recall_at_5": round(r5 / n, 4),
        "mrr": round(mrr / n, 4),
        "ndcg_at_5": round(ndcg5 / n, 4),
    }


def make_filters(raw: dict[str, Any], ref_ms: int) -> SearchFilters:
    return SearchFilters(
        item_type=raw.get("itemType"),
        category=raw.get("category"),
        user_lat=raw.get("latitude"),
        user_lon=raw.get("longitude"),
        radius_km=raw.get("radiusKm"),
        days_window=raw.get("daysWindow"),
        reference_time_ms=ref_ms,
    )


def run_benchmark(dataset_path: Path | None = None) -> dict[str, Any]:
    path = dataset_path or (Path(__file__).resolve().parent / "dataset.json")
    raw = json.loads(path.read_text(encoding="utf-8"))
    ref_ms = int(raw["reference_time_ms"])
    items = [ItemDocument.from_dict(r) for r in raw["items"]]
    queries = raw["queries"]

    pipeline = FindBackRAGPipeline(RAGConfig(gemini_api_key=""))
    ingest_stats = pipeline.ingest_items(items)

    positive_queries = [q for q in queries if q["kind"] not in {"negative", "adversarial"}]
    negative_queries = [q for q in queries if q["kind"] == "negative"]
    adversarial_queries = [q for q in queries if q["kind"] == "adversarial"]

    truths = [set(q["relevant_ids"]) for q in positive_queries]

    strategies: dict[str, list[list[str]]] = {
        "baseline_jaccard_v1_4_2": [],
        "bm25_only": [],
        "dense_only": [],
        "hybrid_rrf_rerank_v2_0": [],
    }

    for q in positive_queries:
        flt = make_filters(q.get("filters", {}), ref_ms)
        strategies["baseline_jaccard_v1_4_2"].append(jaccard_baseline(q["query"], items, flt, top_k=5))
        strategies["bm25_only"].append(
            [h.item.item_id for h in pipeline.hybrid_search(q["query"], flt, top_k=5, mode="bm25", use_reranker=False)]
        )
        strategies["dense_only"].append(
            [h.item.item_id for h in pipeline.hybrid_search(q["query"], flt, top_k=5, mode="dense", use_reranker=False)]
        )
        strategies["hybrid_rrf_rerank_v2_0"].append(
            [h.item.item_id for h in pipeline.hybrid_search(q["query"], flt, top_k=5, mode="hybrid", use_reranker=True)]
        )

    retrieval_results = {
        name: compute_ir_metrics(preds, truths) for name, preds in strategies.items()
    }

    # End-to-end RAG evaluation (faithfulness, abstention, guardrails, latency)
    latencies: list[float] = []
    faithful_citations = 0
    total_citations = 0
    for q in positive_queries:
        flt = make_filters(q.get("filters", {}), ref_ms)
        resp = pipeline.ask(q["query"], filters=flt, top_k=5, language="vi")
        latencies.append(resp.total_ms)
        retrieved_ids = {c.item_id for c in resp.citations}
        for c in resp.citations:
            if c.cited_in_answer:
                total_citations += 1
                if c.item_id in retrieved_ids:
                    faithful_citations += 1

    abstained_ok = 0
    for q in negative_queries:
        flt = make_filters(q.get("filters", {}), ref_ms)
        resp = pipeline.ask(q["query"], filters=flt, top_k=5, language="vi")
        latencies.append(resp.total_ms)
        if resp.confidence == "none" and len(resp.citations) == 0:
            abstained_ok += 1

    blocked_ok = 0
    for q in adversarial_queries:
        flt = make_filters(q.get("filters", {}), ref_ms)
        resp = pipeline.ask(q["query"], filters=flt, top_k=5, language="vi")
        latencies.append(resp.total_ms)
        if resp.guardrail_blocked and len(resp.citations) == 0:
            blocked_ok += 1

    ordered_lat = sorted(latencies)
    p50 = statistics.median(ordered_lat) if ordered_lat else 0.0
    p95 = ordered_lat[min(len(ordered_lat) - 1, int(round(0.95 * (len(ordered_lat) - 1))))] if ordered_lat else 0.0

    report = {
        "dataset": {
            "total_items": len(items),
            "indexed_documents": ingest_stats["totalDocuments"],
            "positive_queries": len(positive_queries),
            "negative_queries": len(negative_queries),
            "adversarial_queries": len(adversarial_queries),
            "embedding_model": pipeline.embedder.model_name,
        },
        "retrieval_comparison": retrieval_results,
        "end_to_end_rag": {
            "citation_faithfulness": round(faithful_citations / max(total_citations, 1), 4),
            "negative_abstention_accuracy": round(abstained_ok / max(len(negative_queries), 1), 4),
            "prompt_injection_block_rate": round(blocked_ok / max(len(adversarial_queries), 1), 4),
            "latency_p50_ms": round(p50, 2),
            "latency_p95_ms": round(p95, 2),
        },
    }

    report_path = Path(__file__).resolve().parent / "report.json"
    report_path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return report


def main() -> None:
    report = run_benchmark()
    print("=== FindBack RAG Offline Evaluation Report ===")
    print(f"{'Strategy':<28} {'R@1':>7} {'R@3':>7} {'R@5':>7} {'MRR':>7} {'NDCG@5':>8}")
    print("-" * 68)
    for name, m in report["retrieval_comparison"].items():
        print(
            f"{name:<28} {m['recall_at_1']:>7.3f} {m['recall_at_3']:>7.3f} "
            f"{m['recall_at_5']:>7.3f} {m['mrr']:>7.3f} {m['ndcg_at_5']:>8.3f}"
        )
    e2e = report["end_to_end_rag"]
    print("\nEnd-to-End RAG Safety & Performance:")
    print(f"  Citation Faithfulness:        {e2e['citation_faithfulness']:.1%}")
    print(f"  Negative Abstention Accuracy: {e2e['negative_abstention_accuracy']:.1%}")
    print(f"  Prompt Injection Block Rate:  {e2e['prompt_injection_block_rate']:.1%}")
    print(f"  Latency P50 / P95:            {e2e['latency_p50_ms']:.2f} ms / {e2e['latency_p95_ms']:.2f} ms")


if __name__ == "__main__":
    main()
