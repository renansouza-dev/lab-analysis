# parser

Python worker service that consumes clinical chemistry exam PDFs referenced via RabbitMQ messages, detects the lab provider, extracts structured results, and publishes the outcome to a queue consumed by the `backend` service.

Full design: see [`parser-service-lld.md`](./parser-service-lld.md).

## Overview

- **Input**: RabbitMQ message with `correlationId` + `fileAddress` (path to a PDF).
- **Output**: RabbitMQ message with `status` (`SUCCESS`/`FAILED`), and the parsed exam JSON when successful.
- **Error handling**: technical failures (missing/corrupt file) retry with backoff before landing in a dead-letter queue; business failures (unknown provider, parse error) are published as normal `FAILED` outcomes — see LLD §9 for the full rule.
- **Runtime**: containerized, deployed to Kubernetes, configured entirely via environment variables.

## Requirements

- Python 3.12+
- RabbitMQ (locally, via Docker, or a shared instance)
- Docker (for containerized build/run)

## Configuration

All configuration is via environment variables (see LLD §10 for the full reference):

| Variable | Example | Required |
|---|---|---|
| `RABBITMQ_HOST` | `localhost` | no (default `localhost`) |
| `RABBITMQ_PORT` | `5672` | no (default `5672`) |
| `RABBITMQ_USER` | `user` | yes |
| `RABBITMQ_PASSWORD` | `pass` | yes |
| `RABBITMQ_VHOST` | `/` | no (default `/`) |
| `QUEUE_PARSE_REQUEST` | `exam.parse.request` | no (default `exam.parse.request`) |
| `QUEUE_PARSE_RESPONSE` | `exam.parse.response` | no (default `exam.parse.response`) |
| `QUEUE_PARSE_DLQ` | `exam.parse.dlq` | no (default `exam.parse.dlq`) |
| `EXCHANGE_DLX` | `exam.dlx` | no (default `exam.dlx`) |
| `MAX_RETRIES` | `3` | no (default `3`) |
| `RETRY_BACKOFF_BASE_MS` | `2000` | no (default `2000`) |
| `PREFETCH_COUNT` | `1` | no (default `1`) |
| `LOG_LEVEL` | `INFO` | no (default `INFO`) |
| `HEALTHCHECK_PORT` | `8000` | no (default `8000`) |

## Local development

```bash
# create and activate a virtual environment
python -m venv .venv
source .venv/bin/activate

# install dependencies
pip install -r requirements.txt

# run the service
uvicorn app.main:app --host 0.0.0.0 --port 5000 --reload
```

## Running RabbitMQ locally

```bash
docker run -d --name rabbitmq -p 5672:5672 -p 15672:15672 rabbitmq:4.3.4-management-alpine
```

Management UI: http://localhost:15672 (default `user`/`pass`).

## Build (Docker)

```bash
docker build -t parser:local .
```

## Run (Docker)

```bash
docker run --rm --env-file .env -p 8000:8000 parser:local
```

## Run with docker-compose (service + RabbitMQ)

```bash
docker-compose up --build
```

## Tests

```bash
pip install -r requirements-dev.txt
python -m pytest --cov=app --cov-report=term-missing tests/
```

## Project structure (planned)

```
parser/
├── main.py                  # entrypoint: wires consumer, registry, publisher
├── consumer.py              # MessageConsumer (pika)
├── publisher.py             # MessagePublisher
├── validator.py             # RequestValidator
├── file_fetcher.py          # FileFetcher
├── pdf_validator.py         # PdfFileValidator
├── provider_detector.py     # ProviderDetector
├── retry_handler.py         # RetryHandler
├── providers/               # ExamParser implementations, one per lab provider
│   ├── base.py              # ExamParser protocol
│   └── ...
├── outcome_builder.py       # OutcomeBuilder
└── health.py                # liveness/readiness HTTP endpoint
tests/
Dockerfile
docker-compose.yml
requirements.txt
```

> Note: this project is currently in the design phase. Structure and commands above reflect the intended layout from the LLD; adjust once the initial implementation lands.

## Kubernetes

Deployed as a stateless Deployment; config via `ConfigMap`, secrets (RabbitMQ credentials) via `Secret`. See LLD §11 for probes, graceful shutdown, and scaling notes.

## Related services

- **backend** — consumes `exam.parse.result` for consolidation and time-series analysis (separate service).