"""Unit tests for hybrid retrieval (Dense + BM25 + RRF + geo-temporal filters)."""

from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from findback_rag.config import RAGConfig
from findback_rag.pipeline import FindBackRAGPipeline
from findback_rag.schemas import ItemDocument, SearchFilters


class HybridRetrievalTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        dataset_path = Path(__file__).resolve().parents[1] / "eval" / "dataset.json"
        raw = json.loads(dataset_path.read_text(encoding="utf-8"))
        cls.ref_ms = int(raw["reference_time_ms"])
        cls.items = [ItemDocument.from_dict(r) for r in raw["items"]]
        cls.pipeline = FindBackRAGPipeline(RAGConfig(gemini_api_key=""))
        cls.pipeline.ingest_items(cls.items)

    def test_synonym_retrieval_matches_bop_ca_phe_to_vi_nau(self) -> None:
        hits = self.pipeline.hybrid_search(
            "tôi bị rớt bóp da màu cà phê ở thư viện",
            filters=SearchFilters(item_type="FOUND", reference_time_ms=self.ref_ms),
            top_k=3,
        )
        self.assertGreater(len(hits), 0)
        self.assertEqual(hits[0].item.item_id, "found-wallet-brown")

    def test_cross_lingual_english_query_finds_vietnamese_report(self) -> None:
        hits = self.pipeline.hybrid_search(
            "lost brown leather wallet near university library",
            filters=SearchFilters(item_type="FOUND", reference_time_ms=self.ref_ms),
            top_k=3,
        )
        self.assertGreater(len(hits), 0)
        self.assertEqual(hits[0].item.item_id, "found-wallet-brown")

    def test_excludes_returned_items_and_blocked_users(self) -> None:
        hits = self.pipeline.hybrid_search(
            "ví da nâu thư viện",
            filters=SearchFilters(
                item_type="FOUND",
                blocked_user_ids=("u_finder_1",),
                reference_time_ms=self.ref_ms,
            ),
            top_k=5,
        )
        ids = [h.item.item_id for h in hits]
        self.assertNotIn("found-old-wallet-closed", ids)
        self.assertNotIn("found-wallet-brown", ids)

    def test_geo_radius_filter_isolates_nearby_district(self) -> None:
        hits = self.pipeline.hybrid_search(
            "ví da đen",
            filters=SearchFilters(
                item_type="FOUND",
                user_lat=10.772,
                user_lon=106.698,
                radius_km=3.0,
                reference_time_ms=self.ref_ms,
            ),
            top_k=3,
        )
        self.assertGreater(len(hits), 0)
        self.assertEqual(hits[0].item.item_id, "found-wallet-black-d1")
        self.assertTrue(all((h.distance_km or 0.0) <= 3.0 for h in hits))

    def test_idempotent_reingestion_skips_unchanged_documents(self) -> None:
        stats = self.pipeline.ingest_items(self.items[:3])
        self.assertEqual(stats["indexed"], 0)
        self.assertEqual(stats["skipped"], 3)


if __name__ == "__main__":
    unittest.main()
