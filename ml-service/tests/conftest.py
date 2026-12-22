import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.models.cache import CACHE

TOKEN = "test-token-" + "x" * 40


@pytest.fixture
def client():
    CACHE.clear()
    return TestClient(create_app(token=TOKEN), headers={"Authorization": f"Bearer {TOKEN}"})


@pytest.fixture
def anon():
    return TestClient(create_app(token=TOKEN))
