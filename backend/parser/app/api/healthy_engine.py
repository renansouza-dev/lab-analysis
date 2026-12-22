from app.rabbit.rabbitmq import RabbitMQClient


class HealthCheckService:
    def __init__(self, rabbitmq: RabbitMQClient):
        self.rabbitmq = rabbitmq
        self.startup_complete = False
        self.shutting_down = False

    async def startup(self):
        self.shutting_down = False

        # Tentativa inicial. Mesmo se falhar, a API pode iniciar,
        # permanecendo não pronta até o RabbitMQ voltar.
        rabbitmq_available = await self.rabbitmq.connect()

        self.startup_complete = True

        return rabbitmq_available

    async def shutdown(self):
        self.shutting_down = True
        self.startup_complete = False

        await self.rabbitmq.close()

    async def get_liveness(self):
        if self.shutting_down:
            return {
                "status": "shutting_down",
            }, 503

        return {
            "status": "alive",
        }, 200

    async def get_startup(self):
        if not self.startup_complete:
            return {
                "status": "starting",
            }, 503

        return {
            "status": "started",
        }, 200

    async def get_readiness(self):
        if self.shutting_down:
            return {
                "status": "not_ready",
                "reason": "application_shutting_down",
            }, 503

        if not self.startup_complete:
            return {
                "status": "not_ready",
                "reason": "application_starting",
            }, 503

        rabbitmq_available = await self.rabbitmq.is_healthy()

        if not rabbitmq_available:
            return {
                "status": "not_ready",
                "dependencies": {
                    "rabbitmq": "unavailable",
                },
            }, 503

        return {
            "status": "ready",
            "dependencies": {
                "rabbitmq": "available",
            },
        }, 200

    async def get_detailed_health(self):
        rabbitmq_available = await self.rabbitmq.is_healthy()

        is_healthy = (
            self.startup_complete
            and not self.shutting_down
            and rabbitmq_available
        )

        result = {
            "status": "healthy" if is_healthy else "unhealthy",
            "application": {
                "startup_complete": self.startup_complete,
                "shutting_down": self.shutting_down,
            },
            "dependencies": {
                "rabbitmq": {
                    "status": (
                        "available"
                        if rabbitmq_available
                        else "unavailable"
                    ),
                },
            },
        }

        return result, 200 if is_healthy else 503
