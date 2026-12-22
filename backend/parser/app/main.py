from contextlib import asynccontextmanager
import logging
from fastapi import FastAPI


from app.api.health import create_health_router
from app.api.healthy_engine import HealthCheckService
from app.config.config import QueueConfig, RabbitMQConfig, StorageConfig
from app.rabbit.consumer import RabbitConsumer
from app.rabbit.rabbitmq import RabbitMQClient


rabbitmq_queues = QueueConfig.from_env()
rabbitmq_config = RabbitMQConfig.from_env()
storage_config = StorageConfig.from_env()

rabbitmq = RabbitMQClient(rabbitmq_config.url)
health_service = HealthCheckService(rabbitmq)
consumer = RabbitConsumer(rabbitmq, rabbitmq_queues)


logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info(f"Application started.")

    rabbitmq_available = await health_service.startup()
    logger.info(f"RabbitMQ available: {rabbitmq_available}")

    message = await consumer.consume()
    logger.info(f"Message consumed '{message}'")

    yield

    await health_service.shutdown()

    print("Aplicação shutdown.")

app = FastAPI(
    title="Lab Analisys Parser Service",
    lifespan=lifespan,
)

app.include_router(
    create_health_router(health_service)
)