"""Service-level behaviour: authentication, limits, validation and privacy of error messages."""

import json

import pytest

from app import config


def test_health_needs_no_token(anon):
    assert anon.get("/health").json() == {"status": "ok"}


@pytest.mark.parametrize("header", [None, "Bearer wrong", "Basic abc", "Bearer "])
def test_endpoints_need_the_service_token(anon, header):
    headers = {"Authorization": header} if header else {}
    assert anon.get("/v1/models", headers=headers).status_code == 401
    r = anon.post("/v1/forecast/spending", json={"daily": [], "asOf": "2026-12-21"}, headers=headers)
    assert r.status_code == 401


def test_api_docs_are_not_exposed(anon, client):
    for path in ("/docs", "/redoc", "/openapi.json"):
        assert anon.get(path).status_code == 401
        assert client.get(path).status_code == 404


def test_oversized_body_rejected(client):
    body = "x" * (config.MAX_BODY_BYTES + 1)
    r = client.post("/v1/forecast/spending", content=body, headers={"Content-Type": "application/json"})
    assert r.status_code == 413


def test_validation_errors_never_echo_submitted_values(client):
    secret_title = "Call Dr Mehta about my biopsy results"
    r = client.post("/v1/predict/task-priority",
                    json={"history": [{"title": secret_title, "priority": 9}], "items": [{"title": "x"}]})
    assert r.status_code == 422
    assert "biopsy" not in r.text and "Mehta" not in r.text
    assert r.json()["problems"][0]["field"].endswith("priority")


def test_unknown_fields_and_oversized_lists_rejected(client):
    r = client.post("/v1/forecast/spending", json={"daily": [], "asOf": "2026-12-21", "description": "x"})
    assert r.status_code == 422
    too_many = [{"title": "t"}] * 201
    assert client.post("/v1/predict/task-priority", json={"history": [], "items": too_many}).status_code == 422
    assert client.post("/v1/predict/task-priority", json={"history": [], "items": []}).status_code == 422


def test_models_listing(client):
    names = [m["name"] for m in client.get("/v1/models").json()["models"]]
    assert names == ["task-priority", "task-duration", "spending-anomalies", "spending-forecast"]


def test_missing_token_configuration_fails_fast(monkeypatch):
    monkeypatch.setenv("NOVA_ML_TOKEN", "short")
    with pytest.raises(RuntimeError, match="NOVA_ML_TOKEN"):
        config.service_token()


def test_dotenv_loader_reads_only_ml_keys(tmp_path, monkeypatch):
    # The loader must never pull unrelated secrets (cloud AI keys) into this process.
    import os
    monkeypatch.delenv("NOVA_ML_TOKEN", raising=False)
    monkeypatch.delenv("GROQ_API_KEY", raising=False)
    fake_root = tmp_path / "repo"
    (fake_root / "ml-service" / "app").mkdir(parents=True)
    (fake_root / ".env").write_text("GROQ_API_KEY=should-not-load\nNOVA_ML_TOKEN=" + "k" * 40 + "\n", encoding="utf-8")
    monkeypatch.setattr(config, "__file__", str(fake_root / "ml-service" / "app" / "config.py"))
    assert config.service_token() == "k" * 40
    assert "GROQ_API_KEY" not in os.environ


def test_token_is_checked_before_the_body_is_parsed(anon):
    # Audit finding: malformed JSON from an anonymous caller used to get 422 (parsed) instead of 401.
    r = anon.post("/v1/forecast/spending", content="{not json", headers={"Content-Type": "application/json"})
    assert r.status_code == 401


def test_unknown_keys_are_not_echoed_back(client):
    r = client.post("/v1/forecast/spending", json={"daily": [], "asOf": "2026-12-21", "alice@example.com": 1})
    assert r.status_code == 422 and "alice" not in r.text


def test_duplicate_transaction_ids_rejected(client):
    t = {"id": "a", "date": "2026-12-01", "amountMinor": 100, "category": "Dining"}
    r = client.post("/v1/detect/spending-anomalies", json={"transactions": [t, t], "scoreFrom": "2026-12-01"})
    assert r.status_code == 422


def test_cache_entries_expire():
    from app.models.cache import FitCache
    c = FitCache(ttl_seconds=0)
    c.get_or_fit("k", lambda: 1)
    assert c.get_or_fit("k", lambda: 2) == 2

