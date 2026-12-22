# tests/test_health_router.py
from unittest.mock import AsyncMock

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.api.health import create_health_router


ENDPOINTS = [
    ("/health", "get_liveness"),
    ("/startup", "get_startup"),
    ("/ready", "get_readiness"),
    ("/health/detailed", "get_detailed_health"),
]


@pytest.fixture
def health_service() -> AsyncMock:
    return AsyncMock()


@pytest.fixture
def client(health_service: AsyncMock) -> TestClient:
    app = FastAPI()
    app.include_router(create_health_router(health_service))
    return TestClient(app)


@pytest.mark.parametrize("path, service_method", ENDPOINTS)
def test_endpoint_returns_service_payload_and_status(
    client: TestClient, health_service: AsyncMock, path: str, service_method: str
):
    mock_method = getattr(health_service, service_method)
    mock_method.return_value = ({"status": "ok"}, 200)

    response = client.get(path)

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}
    mock_method.assert_awaited_once_with()


@pytest.mark.parametrize("path, service_method", ENDPOINTS)
def test_endpoint_propagates_non_200_status(
    client: TestClient, health_service: AsyncMock, path: str, service_method: str
):
    mock_method = getattr(health_service, service_method)
    mock_method.return_value = (
        {"status": "unhealthy", "detail": "rabbitmq unreachable"},
        503,
    )

    response = client.get(path)

    assert response.status_code == 503
    assert response.json()["status"] == "unhealthy"


@pytest.mark.parametrize("path, _", ENDPOINTS)
def test_endpoint_hidden_from_openapi_schema(client: TestClient, path: str, _: str):
    schema = client.get("/openapi.json").json()
    assert path not in schema["paths"]