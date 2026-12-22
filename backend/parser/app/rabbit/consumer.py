import asyncio
import json
import logging
from typing import Callable

from aio_pika import IncomingMessage

from app.config.config import QueueConfig
from app.rabbit.rabbitmq import RabbitMQClient

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)


class RabbitConsumer:
    """
    Simple message consumer with manual acknowledgment.
    Processes one message at a time.
    """

    def __init__(self, rabbitmq: RabbitMQClient, queue: QueueConfig, prefetch_count: int = 1):
        self.queue_name = queue
        self.connection = rabbitmq
        self.prefetch_count = prefetch_count
        self._consuming = False

    async def consume(self):
        """
        Start consuming messages from the queue.
        Calls message_handler for each message received.
        """

        connection = await self.connection.get_connection()
        channel = await connection.channel()

        await channel.set_qos(prefetch_count=self.prefetch_count)
        queue = await channel.declare_queue(self.queue_name.parse_request, durable=True,)

        logger.info(f"Consuming from '{self.queue_name.parse_request}'")

        async with queue.iterator() as queue_iterator:
            async for message in queue_iterator:
                async with message.process(requeue=True):
                    return json.loads(message.body)
        #             await handler(data)
        # async def process_message(message: IncomingMessage):
            # async with message.process(requeue=True):
                try:
                    return json.loads(message.body)
                except Exception as exepction:
                    logger.error(f'Consume of message failed: {exepction}')
                    raise

        # await queue.consume(process_message)
        

        await asyncio.Future()

    async def close(self):
        """Close the connection."""
        if self.connection:
            await self.connection.close()        