# Lab Analysis API

REST API that receives laboratory exam PDFs, stores the file on disk under its content hash and
records its metadata in a database table that acts as an **outbox**. Publishing to RabbitMQ (so
another service can process the document).

Current version: **0.0.1-SNAPSHOT**. It contains the PDF upload feature only.

## Modules

| Module | Description |
|---|---|
| [`pdf-api-spec`](pdf-api-spec/README.md) | OpenAPI contract, packaged as a jar |
| [`pdf-service`](pdf-service/README.md) | Spring Boot service that implements the contract |
| [`functional-tests`](functional-tests/README.md) | Black-box functional tests (Cucumber + Serenity) against a running service |
| [`performance-tests`](performance-tests/README.md) | Gatling load simulation for the upload endpoint |

```
.
├── pom.xml              # parent POM (Spring Boot 4.1, Java 25)
├── Dockerfile
├── docker-compose.yml
├── pdf-api-spec/        # OpenAPI contract (documents-api.yaml)
├── pdf-service/         # Spring Boot application
├── functional-tests/    # Cucumber + Serenity functional tests
└── performance-tests/   # Gatling simulation
```

## Status

| Feature | State |
|---|---|
| `POST /v1/documents`: PDF upload with content validation (content type, extension and PDF header) | Done |
| File storage in a configurable directory, named after the SHA-256 of the content | Done |
| Duplicate detection: the same content is rejected with `409 Conflict` | Done |
| `DOCUMENTS` table with outbox status and retry columns | Done |
| Functional tests of the upload endpoint (Cucumber + Serenity reports) | Done |
| Outbox relay to RabbitMQ | Planned |

## Requirements

- JDK 25
- Maven 3.9+
- Docker (local Postgres, Docker Compose and the Testcontainers integration tests)

## Quick start

### Spring Boot

Install the modules once, so the service can unpack the spec jar:

```bash
mvn clean install -DskipTests
```

Start Postgres and run the service:

```bash
docker run --name pdf-postgres -d -p 5432:5432 \
  -e POSTGRES_DB=appdb -e POSTGRES_USER=user -e POSTGRES_PASSWORD=pass \
  postgres:18.7-alpine

mvn -pl pdf-service spring-boot:run
```

The API listens on `http://localhost:8080` (base path `/v1`). Started this way, uploaded files go to
`pdf-service/data/documents`: the default `./data/documents` is relative to the module directory.
To change it:

```bash
# Linux/macOS
DOCUMENTS_DIR=/tmp/documents mvn -pl pdf-service spring-boot:run

# Windows (PowerShell)
$env:DOCUMENTS_DIR = "C:\data\documents"; mvn -pl pdf-service spring-boot:run
```

### Docker Compose

```bash
docker compose up --build
```

This starts Grafana LGTM (OpenTelemetry backend for traces, metrics and logs; UI on
`http://localhost:3000`), Postgres and the service on `http://localhost:8080`. The database
credentials come from the `.env` file. The compose file declares no named volumes, so PDFs and
database rows live in anonymous volumes; stop with `docker compose down`, and add `-v` to delete
them.

### Try it

```bash
curl -i -F "file=@exam.pdf;type=application/pdf" http://localhost:8080/v1/documents
```

A successful upload returns `202 Accepted` with no body. The file name must end with `.pdf` and the
part must be declared as `application/pdf`; uploading the same content again returns
`409 Conflict`.

> Exam PDFs may contain personal health data. Keep the storage directory (`data/`) out of version
> control.

## Build and test

| Level | Module | Runs with | Needs |
|---|---|---|---|
| Unit and slice tests | `pdf-service` | `mvn test` | `ApplicationTest` also needs the PostgreSQL started above |
| Integration tests (`*IT`) and JaCoCo coverage gate | `pdf-service` | `mvn verify` | Docker (Testcontainers) |
| Functional tests | `functional-tests` | see [`README.md`](functional-tests/README.md)| The service running on `http://localhost:8080` |
| Performance tests | `performance-tests` | see [`README.md`](performance-tests/README.md) | The service running on `http://localhost:8080`|

```bash
mvn test      # unit and slice tests (H2); ApplicationTest also needs the PostgreSQL started above
mvn verify    # also runs the *IT integration tests (Testcontainers, Docker required) and the JaCoCo coverage gate
```

Details are in the [service README](pdf-service/README.md#testing).

### Functional tests

They exercise the deployed service over HTTP, so start it first (Docker Compose is the simplest
way) and then run the module:

```bash
docker compose up --build -d --wait
cd functional-tests
mvn clean verify
```

The Serenity report is written to `functional-tests/target/site/serenity/index.html`. Options
(another base URL, tag filters) are in the [module README](functional-tests/README.md).

## Roadmap

- Outbox relay: publish stored documents to RabbitMQ with retries.
- File retention and cleanup.