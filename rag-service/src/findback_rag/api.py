"""HTTP microservice exposing FindBack Hybrid RAG endpoints."""

from __future__ import annotations

import os
from typing import Any

from dotenv import load_dotenv
from flask import Flask, jsonify, request
from jsonschema import ValidationError, validate

from .config import RAGConfig
from .pipeline import FindBackRAGPipeline
from .schemas import ItemDocument, SearchFilters

INGEST_SCHEMA = {
    "type": "object",
    "properties": {
        "items": {
            "type": "array",
            "minItems": 1,
            "maxItems": 200,
            "items": {
                "type": "object",
                "properties": {
                    "id": {"type": "string"},
                    "item_id": {"type": "string"},
                    "title": {"type": "string", "minLength": 2, "maxLength": 150},
                    "description": {"type": "string", "maxLength": 2000},
                    "category": {"type": "string"},
                    "type": {"type": "string"},
                    "item_type": {"type": "string"},
                },
                "required": ["title"],
            },
        }
    },
    "required": ["items"],
}

SEARCH_SCHEMA = {
    "type": "object",
    "properties": {
        "query": {"type": "string", "minLength": 1, "maxLength": 600},
        "itemType": {"type": ["string", "null"], "enum": ["LOST", "FOUND", None]},
        "category": {"type": ["string", "null"]},
        "latitude": {"type": ["number", "null"], "minimum": -90, "maximum": 90},
        "longitude": {"type": ["number", "null"], "minimum": -180, "maximum": 180},
        "radiusKm": {"type": ["number", "null"], "minimum": 0.1, "maximum": 500},
        "daysWindow": {"type": ["integer", "null"], "minimum": 1, "maximum": 365},
        "excludeOwnerId": {"type": ["string", "null"]},
        "topK": {"type": "integer", "minimum": 1, "maximum": 20},
        "language": {"type": "string", "enum": ["vi", "en"]},
    },
    "required": ["query"],
}


def _parse_filters(payload: dict[str, Any]) -> SearchFilters:
    return SearchFilters(
        item_type=payload.get("itemType"),
        category=payload.get("category"),
        user_lat=payload.get("latitude"),
        user_lon=payload.get("longitude"),
        radius_km=payload.get("radiusKm"),
        days_window=payload.get("daysWindow"),
        exclude_owner_id=payload.get("excludeOwnerId"),
    )


def create_app(pipeline: FindBackRAGPipeline | None = None) -> Flask:
    load_dotenv()
    rag = pipeline or FindBackRAGPipeline(RAGConfig.from_env())
    app = Flask(__name__)

    @app.get("/health")
    def health():
        return jsonify(
            {
                "status": "ok",
                "service": "findback-rag",
                "version": "2.0.0",
                "indexedDocuments": rag.store.count(),
                "embeddingModel": rag.embedder.model_name,
                "generationModel": rag.generator.model_name,
            }
        )

    @app.get("/v1/metrics")
    def metrics():
        return jsonify(
            {
                "indexedDocuments": rag.store.count(),
                **rag.telemetry.summary(),
            }
        )

    @app.post("/v1/ingest")
    def ingest():
        body = request.get_json(silent=True)
        if not isinstance(body, dict):
            return jsonify({"error": "Invalid JSON body."}), 400
        try:
            validate(instance=body, schema=INGEST_SCHEMA)
            items = [ItemDocument.from_dict(raw) for raw in body["items"]]
        except (ValidationError, KeyError, ValueError) as exc:
            return jsonify({"error": str(exc)}), 400
        return jsonify(rag.ingest_items(items)), 200

    @app.post("/v1/search")
    def search():
        body = request.get_json(silent=True)
        if not isinstance(body, dict):
            return jsonify({"error": "Invalid JSON body."}), 400
        try:
            validate(instance=body, schema=SEARCH_SCHEMA)
        except ValidationError as exc:
            return jsonify({"error": exc.message}), 400

        hits = rag.hybrid_search(
            query=body["query"],
            filters=_parse_filters(body),
            top_k=int(body.get("topK", 5)),
        )
        return jsonify({"query": body["query"], "hits": [h.to_dict() for h in hits]}), 200

    @app.post("/v1/rag/ask")
    def rag_ask():
        body = request.get_json(silent=True)
        if not isinstance(body, dict):
            return jsonify({"error": "Invalid JSON body."}), 400
        try:
            validate(instance=body, schema=SEARCH_SCHEMA)
        except ValidationError as exc:
            return jsonify({"error": exc.message}), 400

        result = rag.ask(
            query=body["query"],
            filters=_parse_filters(body),
            top_k=int(body.get("topK", 5)),
            language=str(body.get("language", "vi")),
        )
        return jsonify(result.to_dict()), 200

    return app


if __name__ == "__main__":
    from waitress import serve

    port = int(os.getenv("PORT", "8080"))
    serve(create_app(), host="0.0.0.0", port=port)
