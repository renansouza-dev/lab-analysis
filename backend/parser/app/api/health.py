from fastapi import APIRouter, Response

from app.api.healthy_engine import HealthCheckService


def create_health_router(
    health_service: HealthCheckService,
) -> APIRouter:
    router = APIRouter(
        tags=["Health"],
    )

    @router.get("/health", include_in_schema=False)
    async def liveness(response: Response):
        result, status_code = (
            await health_service.get_liveness()
        )

        response.status_code = status_code
        return result

    @router.get("/startup", include_in_schema=False)
    async def startup(response: Response):
        result, status_code = (
            await health_service.get_startup()
        )

        response.status_code = status_code
        return result

    @router.get("/ready", include_in_schema=False)
    async def readiness(response: Response):
        result, status_code = (
            await health_service.get_readiness()
        )

        response.status_code = status_code
        return result

    @router.get("/health/detailed", include_in_schema=False)
    async def detailed_health(response: Response):
        result, status_code = (
            await health_service.get_detailed_health()
        )

        response.status_code = status_code
        return result

    return router