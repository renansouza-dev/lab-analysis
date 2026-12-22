import pytest

from app.config.config import RabbitMQConfig, QueueConfig, StorageConfig


def test_rabbitmq_config_from_env_missing(monkeypatch):
    monkeypatch.delenv("RABBITMQ_USER", raising=False)
    monkeypatch.delenv("RABBITMQ_PASS", raising=False)
    monkeypatch.delenv("RABBITMQ_HOST", raising=False)

    # _require is only exercised when there is no default.
    from app.config.config import _require

    with pytest.raises(
        RuntimeError,
        match="Missing required environment variable: TEST_REQUIRED",
    ):
        _require("TEST_REQUIRED")


def test_rabbitmq_config_from_env(monkeypatch):
    monkeypatch.setenv("RABBITMQ_USER", "guest")
    monkeypatch.setenv("RABBITMQ_PASS", "secret")
    monkeypatch.setenv("RABBITMQ_HOST", "localhost")
    monkeypatch.setenv("RABBITMQ_PORT", "5672")

    config = RabbitMQConfig.from_env()

    assert config.user == "guest"
    assert config.password == "secret"
    assert config.host == "localhost"
    assert config.port == 5672
    assert config.url == f"amqp://{config.user}:{config.password}@{config.host}:{config.port}/"


def test_queue_config_default_values(monkeypatch):
    monkeypatch.delenv("QUEUE_PARSE_REQUEST", raising=False)
    monkeypatch.delenv("QUEUE_PARSE_RESPONSE", raising=False)
    monkeypatch.delenv("QUEUE_PARSE_DLQ", raising=False)
    monkeypatch.delenv("EXCHANGE_DLX", raising=False)

    config = QueueConfig.from_env()

    assert config.parse_request == "exam.parse.request"
    assert config.parse_response == "exam.parse.response"
    assert config.parse_dlq == "exam.parse.dlq"
    assert config.dlx_exchange == "exam.dlx"


def test_storage_config_default_values(monkeypatch):
    monkeypatch.delenv("STORAGE_BASE_PATH", raising=False)

    config = StorageConfig.from_env()

    assert config.base_path == "data"