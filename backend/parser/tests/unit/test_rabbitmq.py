from unittest.mock import AsyncMock, MagicMock, patch

import pytest

from app.rabbit.rabbitmq import RabbitMQClient


@pytest.fixture
def client():
    return RabbitMQClient("amqp://user:pass@localhost:5672/")


def test_init(client):
    assert client.connection_url == "amqp://user:pass@localhost:5672/"
    assert client.connection is None


@pytest.mark.asyncio
async def test_connect_when_connection_already_open(client):
    connection = MagicMock()
    connection.is_closed = False

    client.connection = connection

    result = await client.connect()

    assert result is True
    assert client.connection is connection


@pytest.mark.asyncio
async def test_connect_when_connection_already_closed(client):
    old_connection = MagicMock()
    old_connection.is_closed = True

    new_connection = MagicMock()
    new_connection.is_closed = False

    client.connection = old_connection

    with patch(
        "app.rabbit.rabbitmq.aio_pika.connect_robust",
        new=AsyncMock(return_value=new_connection),
    ) as connect:
        result = await client.connect()

    assert result is True
    assert client.connection is new_connection

    connect.assert_awaited_once_with(
        "amqp://user:pass@localhost:5672/",
        timeout=3,
    )


@pytest.mark.asyncio
async def test_connect_when_no_connection(client):
    connection = MagicMock()
    connection.is_closed = False

    with patch(
        "app.rabbit.rabbitmq.aio_pika.connect_robust",
        new=AsyncMock(return_value=connection),
    ) as connect:
        result = await client.connect()

    assert result is True
    assert client.connection is connection

    connect.assert_awaited_once_with(
        "amqp://user:pass@localhost:5672/",
        timeout=3,
    )


@pytest.mark.asyncio
async def test_connect_returns_false_when_new_connection_is_closed(client):
    connection = MagicMock()
    connection.is_closed = True

    with patch(
        "app.rabbit.rabbitmq.aio_pika.connect_robust",
        new=AsyncMock(return_value=connection),
    ):
        result = await client.connect()

    assert result is False
    assert client.connection is connection


@pytest.mark.asyncio
async def test_connect_handles_exception(client):
    with patch(
        "app.rabbit.rabbitmq.aio_pika.connect_robust",
        new=AsyncMock(side_effect=Exception("RabbitMQ unavailable")),
    ):
        result = await client.connect()

    assert result is False
    assert client.connection is None


@pytest.mark.asyncio
async def test_is_healthy_when_connection_is_available(client):
    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=True),
    ) as connect:
        result = await client.is_healthy()

    assert result is True
    connect.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_is_healthy_when_connection_is_unavailable(client):
    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=False),
    ) as connect:
        result = await client.is_healthy()

    assert result is False
    connect.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_get_connection_when_connection_is_available(client):
    connection = MagicMock()
    connection.is_closed = False

    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=True),
    ):
        client.connection = connection

        result = await client.get_connection()

    assert result is connection


@pytest.mark.asyncio
async def test_get_connection_when_connect_fails(client):
    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=False),
    ):
        with pytest.raises(
            RuntimeError,
            match="Unable to connect to RabbitMQ",
        ):
            await client.get_connection()


@pytest.mark.asyncio
async def test_get_connection_when_connection_is_none(client):
    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=True),
    ):
        client.connection = None

        with pytest.raises(
            RuntimeError,
            match="The RabbitMQ connection is unavailable.",
        ):
            await client.get_connection()


@pytest.mark.asyncio
async def test_get_connection_when_connection_is_closed(client):
    connection = MagicMock()
    connection.is_closed = True

    with patch.object(
        client,
        "connect",
        new=AsyncMock(return_value=True),
    ):
        client.connection = connection

        with pytest.raises(
            RuntimeError,
            match="The RabbitMQ connection is closed.",
        ):
            await client.get_connection()


@pytest.mark.asyncio
async def test_create_channel(client):
    channel = AsyncMock()

    connection = MagicMock()
    connection.is_closed = False
    connection.channel = AsyncMock(return_value=channel)

    with patch.object(
        client,
        "get_connection",
        new=AsyncMock(return_value=connection),
    ):
        result = await client.create_channel()

    assert result is channel
    connection.channel.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_close_when_no_connection(client):
    client.connection = None

    await client.close()

    assert client.connection is None


@pytest.mark.asyncio
async def test_close_when_connection_is_open(client):
    connection = MagicMock()
    connection.is_closed = False
    connection.close = AsyncMock()

    client.connection = connection

    await client.close()

    connection.close.assert_awaited_once_with()
    assert client.connection is None


@pytest.mark.asyncio
async def test_close_when_connection_is_already_closed(client):
    connection = MagicMock()
    connection.is_closed = True
    connection.close = AsyncMock()

    client.connection = connection

    await client.close()

    connection.close.assert_not_awaited()
    assert client.connection is None