from unittest.mock import AsyncMock

import pytest

from app.api.healthy_engine import HealthCheckService


@pytest.fixture
def rabbitmq():
    rabbitmq = AsyncMock()
    rabbitmq.connect.return_value = True
    rabbitmq.is_healthy.return_value = True
    return rabbitmq


@pytest.fixture
def service(rabbitmq):
    return HealthCheckService(rabbitmq)


@pytest.mark.asyncio
async def test_init(service):
    assert service.startup_complete is False
    assert service.shutting_down is False


@pytest.mark.asyncio
async def test_startup_when_rabbitmq_is_available(service, rabbitmq):
    rabbitmq.connect.return_value = True

    result = await service.startup()

    assert result is True
    assert service.startup_complete is True
    assert service.shutting_down is False

    rabbitmq.connect.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_startup_when_rabbitmq_is_unavailable(service, rabbitmq):
    rabbitmq.connect.return_value = False

    result = await service.startup()

    assert result is False
    assert service.startup_complete is True
    assert service.shutting_down is False

    rabbitmq.connect.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_startup_resets_shutting_down(service, rabbitmq):
    service.shutting_down = True
    rabbitmq.connect.return_value = True

    await service.startup()

    assert service.shutting_down is False
    assert service.startup_complete is True


@pytest.mark.asyncio
async def test_shutdown(service, rabbitmq):
    service.startup_complete = True
    service.shutting_down = False

    await service.shutdown()

    assert service.shutting_down is True
    assert service.startup_complete is False

    rabbitmq.close.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_liveness_when_running(service):
    service.shutting_down = False

    result, status_code = await service.get_liveness()

    assert result == {
        "status": "alive",
    }
    assert status_code == 200


@pytest.mark.asyncio
async def test_liveness_when_shutting_down(service):
    service.shutting_down = True

    result, status_code = await service.get_liveness()

    assert result == {
        "status": "shutting_down",
    }
    assert status_code == 503


@pytest.mark.asyncio
async def test_startup_status_when_starting(service):
    service.startup_complete = False

    result, status_code = await service.get_startup()

    assert result == {
        "status": "starting",
    }
    assert status_code == 503


@pytest.mark.asyncio
async def test_startup_status_when_started(service):
    service.startup_complete = True

    result, status_code = await service.get_startup()

    assert result == {
        "status": "started",
    }
    assert status_code == 200


@pytest.mark.asyncio
async def test_readiness_when_shutting_down(service):
    service.shutting_down = True

    result, status_code = await service.get_readiness()

    assert result == {
        "status": "not_ready",
        "reason": "application_shutting_down",
    }
    assert status_code == 503

    service.rabbitmq.is_healthy.assert_not_awaited()


@pytest.mark.asyncio
async def test_readiness_when_starting(service):
    service.shutting_down = False
    service.startup_complete = False

    result, status_code = await service.get_readiness()

    assert result == {
        "status": "not_ready",
        "reason": "application_starting",
    }
    assert status_code == 503

    service.rabbitmq.is_healthy.assert_not_awaited()


@pytest.mark.asyncio
async def test_readiness_when_rabbitmq_unavailable(service, rabbitmq):
    service.shutting_down = False
    service.startup_complete = True
    rabbitmq.is_healthy.return_value = False

    result, status_code = await service.get_readiness()

    assert result == {
        "status": "not_ready",
        "dependencies": {
            "rabbitmq": "unavailable",
        },
    }
    assert status_code == 503

    rabbitmq.is_healthy.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_readiness_when_everything_is_available(service, rabbitmq):
    service.shutting_down = False
    service.startup_complete = True
    rabbitmq.is_healthy.return_value = True

    result, status_code = await service.get_readiness()

    assert result == {
        "status": "ready",
        "dependencies": {
            "rabbitmq": "available",
        },
    }
    assert status_code == 200

    rabbitmq.is_healthy.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_detailed_health_when_healthy(service, rabbitmq):
    service.startup_complete = True
    service.shutting_down = False
    rabbitmq.is_healthy.return_value = True

    result, status_code = await service.get_detailed_health()

    assert result == {
        "status": "healthy",
        "application": {
            "startup_complete": True,
            "shutting_down": False,
        },
        "dependencies": {
            "rabbitmq": {
                "status": "available",
            },
        },
    }
    assert status_code == 200

    rabbitmq.is_healthy.assert_awaited_once_with()


@pytest.mark.asyncio
async def test_detailed_health_when_starting(service, rabbitmq):
    service.startup_complete = False
    service.shutting_down = False
    rabbitmq.is_healthy.return_value = True

    result, status_code = await service.get_detailed_health()

    assert result == {
        "status": "unhealthy",
        "application": {
            "startup_complete": False,
            "shutting_down": False,
        },
        "dependencies": {
            "rabbitmq": {
                "status": "available",
            },
        },
    }
    assert status_code == 503


@pytest.mark.asyncio
async def test_detailed_health_when_shutting_down(service, rabbitmq):
    service.startup_complete = True
    service.shutting_down = True
    rabbitmq.is_healthy.return_value = True

    result, status_code = await service.get_detailed_health()

    assert result["status"] == "unhealthy"
    assert result["application"] == {
        "startup_complete": True,
        "shutting_down": True,
    }
    assert result["dependencies"]["rabbitmq"]["status"] == "available"
    assert status_code == 503


@pytest.mark.asyncio
async def test_detailed_health_when_rabbitmq_unavailable(service, rabbitmq):
    service.startup_complete = True
    service.shutting_down = False
    rabbitmq.is_healthy.return_value = False

    result, status_code = await service.get_detailed_health()

    assert result == {
        "status": "unhealthy",
        "application": {
            "startup_complete": True,
            "shutting_down": False,
        },
        "dependencies": {
            "rabbitmq": {
                "status": "unavailable",
            },
        },
    }
    assert status_code == 503