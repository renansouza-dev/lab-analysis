import os
from dataclasses import dataclass


def _require(key: str, default: str | None = None) -> str:
    value = os.getenv(key)
    if value is not None:
        return value

    if default is not None:
        return default

    raise RuntimeError(f"Missing required environment variable: {key}")


@dataclass
class RabbitMQConfig:
    user: str
    password: str
    host: str
    port: int

    @classmethod
    def from_env(cls) -> "RabbitMQConfig":
        return cls(
            user=_require("RABBITMQ_USER", "user"),
            password=_require("RABBITMQ_PASS", "pass"),
            host=_require("RABBITMQ_HOST", "localhost"),
            port=int(os.getenv("RABBITMQ_PORT", "5672")),
        )

    @property
    def url(self) -> str:
        return f"amqp://{self.user}:{self.password}@{self.host}:{self.port}/"


@dataclass
class QueueConfig:
    parse_request: str
    parse_response: str
    parse_dlq: str
    dlx_exchange: str

    @classmethod
    def from_env(cls) -> "QueueConfig":
        return cls(
            parse_request=_require("QUEUE_PARSE_REQUEST", "exam.parse.request"),
            parse_response=_require("QUEUE_PARSE_RESPONSE", "exam.parse.response"),
            parse_dlq=_require("QUEUE_PARSE_DLQ", "exam.parse.dlq"),
            dlx_exchange=_require("EXCHANGE_DLX", "exam.dlx"),
        )


@dataclass
class StorageConfig:
    base_path: str

    @classmethod
    def from_env(cls):
        return cls(
            base_path=os.environ.get(
                "STORAGE_BASE_PATH",
                "data"
            )
        )