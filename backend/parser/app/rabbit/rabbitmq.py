from typing import Optional

import aio_pika
from aio_pika.abc import (
    AbstractChannel,
    AbstractRobustConnection,
)


class RabbitMQClient:
    def __init__(self, connection_url: str):
        self.connection_url = connection_url
        self.connection: Optional[AbstractRobustConnection] = None

    async def connect(self) -> bool:
        if self.connection is not None:
            if not self.connection.is_closed:
                return True

        try:
            connection = await aio_pika.connect_robust(
                self.connection_url,
                timeout=3,
            )

            self.connection = connection

            return not connection.is_closed

        except Exception:
            self.connection = None
            return False

    async def is_healthy(self) -> bool:
        return await self.connect()

    async def get_connection(self) -> AbstractRobustConnection:
        is_connected = await self.connect()

        if not is_connected:
            raise RuntimeError(
                "Unable to connect to RabbitMQ"
            )

        connection = self.connection

        if connection is None:
            raise RuntimeError(
                "The RabbitMQ connection is unavailable."
            )

        if connection.is_closed:
            raise RuntimeError(
                "The RabbitMQ connection is closed."
            )

        return connection

    async def create_channel(self) -> AbstractChannel:
        connection = await self.get_connection()

        return await connection.channel()

    async def close(self):
        connection = self.connection

        if connection is not None:
            if not connection.is_closed:
                await connection.close()

            self.connection = None