import runpy
from unittest.mock import AsyncMock, MagicMock, patch

import pytest


@pytest.mark.asyncio
async def test_lifespan():
    import app.main as main

    main.health_service.startup = AsyncMock(return_value=True)
    main.health_service.shutdown = AsyncMock()

    async with main.lifespan(main.app):
        main.health_service.startup.assert_awaited_once_with()
        main.health_service.shutdown.assert_not_awaited()

    main.health_service.shutdown.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_lifespan_when_rabbitmq_is_unavailable():
    import app.main as main

    main.health_service.startup = AsyncMock(return_value=False)
    main.health_service.shutdown = AsyncMock()

    async with main.lifespan(main.app):
        main.health_service.startup.assert_awaited_once_with()

    main.health_service.shutdown.assert_awaited_once_with()