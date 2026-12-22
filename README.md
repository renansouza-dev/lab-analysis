# Lab Analysis

> Understand how your lab results change over time, even when your exams come from different providers.

Lab reports arrive as PDFs, each provider with its own layout, naming and units, which makes it hard to see trends across years. **Lab Analysis** ingests those PDFs, extracts the results into a structured, provider-independent format, and (soon) lets you compare each indicator over time.

> **Status:** early development. Version `0.1.0` covers the PDF upload flow only.

## Goals

- **Ingest** lab report PDFs reliably (validated, deduplicated, durably stored).
- **Parse** them into structured data, with one pluggable parser per provider.
- **Compare** the same indicator across exams and providers over time.
- **Stay cloud-ready:** containerized, configured through environment variables, observable from day one, even though it runs locally at first.
- *(Later)* Optionally feed **anonymized** data to a configurable AI model for analysis.

## How it works

```mermaid
flowchart LR
    Client([Client]) -->|upload PDF| API[pdf-service]
    API --> FS[(PDF storage)]
    API --> DB[(PostgreSQL<br/>documents + outbox)]
    API -. outbox .-> Q1{{RabbitMQ<br/>input queue}}
    Q1 -.-> Parser[parser]
    Parser -.-> Q2{{RabbitMQ<br/>result queue}}
    Parser -.-> DLQ{{Dead letter queue}}
    Q2 -.-> API
```

Solid lines exist today; dashed lines are planned.

1. The client uploads a PDF to `pdf-service`, which validates it (content type, extension, PDF signature, size) and answers `202 Accepted`.
2. The file is stored under its **SHA-256** name, so re-uploading the same content is detected and answered with `409 Conflict`.
3. A row in the `documents` table acts as an **outbox**: it tracks whether the document has been handed over for processing (`STORED`, `IN_PROGRESS`, `SENT`, `FAILURE`).
4. *(Planned)* The outbox publishes a message with the file location to RabbitMQ; the Python `parser` reads the PDF, extracts the results, and publishes the outcome to another queue. Unreadable files go to a dead letter queue after retries.

## Repository layout

```text
.
├── backend/
│   ├── api/
│   │   ├── pdf-api-spec/     # OpenAPI contract (contract-first, generates the Java API interfaces)
│   │   └── pdf-service/      # Spring Boot service: upload, storage, outbox
│   └── parser/               # Python PDF parser driven by RabbitMQ (in development)
├── frontend/                 # Web client (not started)
├── infrastructure/           # Deployment and local environment (not started)
└── tests/                    # Cross-service tests (not started)
```

| Module | Stack | Responsibility | Status |
|---|---|---|---|
| `backend/api/pdf-api-spec` | OpenAPI | Single source of truth for the HTTP contract | Available |
| `backend/api/pdf-service` | Java 25, Spring Boot 4, PostgreSQL, Flyway | Receive, validate, store and register PDFs | Available |
| `backend/parser` | Python, RabbitMQ | Extract structured results from PDFs, one parser per provider | In development |
| `frontend` | TBD | Visualize results and trends | Planned |
| `infrastructure` | TBD | Local environment and deployment | Planned |
| `tests` | TBD | End-to-end tests across services | Planned |

## Tech highlights

- **Contract-first API:** the OpenAPI spec generates the controller interface, so code and documentation cannot drift apart.
- **Outbox pattern:** database and message broker stay consistent without distributed transactions.
- **Observability built in:** OpenTelemetry traces, metrics and logs, plus an `X-Trace-Id` header on every response.
- **Layered testing:** unit tests, integration tests with Testcontainers, and load tests with Gatling.

## Getting started

Each application documents how to build, run and test it, plus its configuration and other details, in its own README. Head to the application you want to run:

- [`backend/api/pdf-service`](backend/api/pdf-service/README.md)

## A note on privacy

Lab results are health data. Logs and traces must never contain file names, patient names or document contents; documents are identified by their content hash only.

## License

Not defined yet.