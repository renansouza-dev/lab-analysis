# Low-Level Design — `parser` Service

## 1. Purpose & Scope

`parser` is a Python worker service that consumes exam-processing requests from RabbitMQ, reads a clinical chemistry PDF referenced in the request, detects which lab provider produced it, extracts structured results using a provider-specific parser, and publishes the outcome (success or business failure) to a downstream queue consumed by the `backend` service.

Out of scope for this document: `backend` internals, frontend, cross-time analysis logic, AI-assisted analysis.

## 2. Responsibilities

- Consume messages from an **input queue**.
- Validate the message payload (schema-level validation).
- Resolve and validate the referenced PDF file (exists, non-empty, readable).
- Detect the originating provider from the PDF content.
- Delegate parsing to a provider-specific parser implementation.
- Publish a normalized outcome message to an **output queue** for `backend`, whether parsing succeeded or the provider/parse could not be resolved.
- Route technical failures to a **dead-letter queue (DLQ)** via a dead-letter exchange — no retry.
- Run as a stateless, horizontally scalable container in Kubernetes, configured entirely via environment variables.

## 3. Assumption to confirm

The payload field `fileAddress` is treated as a **path resolvable by the service** (e.g. a shared volume / mounted path such as an NFS or PVC mount in Kubernetes). If it should instead be a remote URI (S3, HTTP, etc.), the `FileFetcher` component described in §7.3 is the seam to swap — the rest of the design is unaffected. Flag this back if remote fetch is actually needed now rather than later.

## 4. High-Level Architecture

```mermaid
graph LR
    subgraph RabbitMQ
        IQ[(exam.parse.request\ninput queue)]
        OQ[(exam.parse.response\noutput queue)]
        DLX{{exam.dlx\ndead-letter exchange}}
        DLQ[(exam.parse.dlq\ndead-letter queue)]
    end

    Producer[Upstream producer\ne.g. backend / API] -->|publish request| IQ
    IQ -->|consume| Parser[parser service]
    Parser -->|publish outcome\nSUCCESS or FAILED| OQ
    Parser -->|nack, requeue=false, on technical error| IQ
    IQ -.->|x-dead-letter-exchange| DLX
    DLX -->|routing key| DLQ
    OQ -->|consume| Backend[backend service]
```

## 5. RabbitMQ Topology

Simple, direct queues (no topic exchange needed for request/response traffic — single consumer type, single producer type). A dedicated **dead-letter exchange** handles failure routing, which is the idiomatic RabbitMQ way to dead-letter (a queue's `x-dead-letter-exchange` argument points at an exchange, not directly at another queue).

| Resource | Type | Purpose |
|---|---|---|
| `exam.parse.request` | queue | Input: parse requests. Declared with `x-dead-letter-exchange: exam.dlx` so a rejected message is routed to the DLQ automatically |
| `exam.parse.response` | queue | Output: success + business-failure outcomes for `backend` | 
| `exam.dlx` | exchange (fanout or direct) | Dead-letter exchange; the only thing bound to it is `exam.parse.dlq` |
| `exam.parse.dlq` | queue | Bound to `exam.dlx`. Final resting place for structurally invalid messages and technical failures |

**Failure routing (no retry):**

1. On a **technical** failure or a **structurally invalid** message (see §9), the consumer `nack`s (or `reject`s) the delivery with `requeue=False`.
2. Because `exam.parse.request` is declared with `x-dead-letter-exchange: exam.dlx`, RabbitMQ automatically republishes the message to `exam.dlx`, which routes it to `exam.parse.dlq`.
3. Original failure context (exception type/message, timestamp) is attached as message headers before the `nack` — RabbitMQ preserves the original body and appends its own `x-death` header, so no manual DLQ-publish step is needed.
4. There is no retry loop: a failure is either a genuine one-shot event (dead-lettered immediately) or, in practice, is expected to be resolved out of band (e.g. a fixed file, a redeployed provider parser) and the request re-submitted upstream.

This keeps the service fully stateless — no retry counters, no backoff timers to manage.

## 6. Message Contracts (Entities)

### 6.1 Consumed message — `exam.parse.request`

```json
{
  "correlationId": "b3f1c2b0-2f7b-4b1a-9b1a-2b0f5e6a1234",
  "fileAddress": "/data/incoming/provider-x/2026-08-25-exam.pdf",
  "requestAt": "2026-08-25T10:15:00Z",
  "metadata": {
    "sourceSystem": "backend"
  }
}
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `correlationId` | string (UUID) | yes | Propagated unchanged to the output/DLQ messages; also used for log correlation |
| `fileAddress` | string | yes | Path to the PDF, see §3 |
| `requestAt` | string (ISO-8601) | no | Informational |
| `metadata` | object | no | Free-form, passed through if present |

Validation rule: message is **structurally invalid** (missing `correlationId` or `fileAddress`, or malformed JSON) → the delivery is `nack`ed (`requeue=False`) and dead-lettered via `exam.dlx` to `exam.parse.dlq`.

### 6.2 Published message — `exam.parse.response` (success)

```json
{
  "correlationId": "b3f1c2b0-2f7b-4b1a-9b1a-2b0f5e6a1234",
  "status": "SUCCESS",
  "provider": "provider-x",
  "reason": null,
  "examResult": {
    "provider": "provider-x",
    "collectedAt": "2026-08-20T08:30:00Z",
    "patientRef": null,
    "tests": [
      {
        "code": "GLU",
        "name": "Glucose",
        "value": 92,
        "unit": "mg/dL",
        "referenceRange": "70-99",
        "flag": "NORMAL"
      }
    ]
  },
  "sourceFile": "/data/incoming/provider-x/2026-08-25-exam.pdf",
  "processedAt": "2026-08-25T10:15:04Z"
}
```

### 6.3 Published message — `exam.parse.response` (business failure: unknown provider / parse failure)

```json
{
  "correlationId": "b3f1c2b0-2f7b-4b1a-9b1a-2b0f5e6a1234",
  "status": "FAILED",
  "provider": null,
  "reason": "UNKNOWN_PROVIDER",
  "examResult": null,
  "sourceFile": "/data/incoming/provider-x/2026-08-25-exam.pdf",
  "processedAt": "2026-08-25T10:15:04Z"
}
```

`reason` enum: `UNKNOWN_PROVIDER` (no registered parser matched the PDF), `PARSE_ERROR` (provider matched but its parser raised while extracting fields).

> Note: this is a normal, expected outcome from the queueing point of view — it is **not** a technical error, so it is published to `exam.parse.response`, never dead-lettered. The branch distinction in this design is simply: *is this a data/logic outcome, or a technical failure?* Data/logic outcome → publish to `exam.parse.response`. Technical failure → `nack(requeue=False)`, handled by the DLX.

### 6.4 DLQ message — `exam.parse.dlq`

RabbitMQ dead-lettering preserves the original message body and appends its own `x-death` header array (reason, exchange, queue, timestamp). The consumer additionally sets custom headers before rejecting, so the message arriving in `exam.parse.dlq` carries:

```json
{
  "body": { "correlationId": "b3f1c2b0-2f7b-4b1a-9b1a-2b0f5e6a1234", "fileAddress": "..." },
  "headers": {
    "x-error-type": "FileNotFoundError",
    "x-error-message": "File does not exist at path /data/incoming/...",
    "x-failed-at": "2026-08-25T10:16:40Z"
  },
  "x-death": [ { "reason": "rejected", "queue": "exam.parse.request", "exchange": "exam.dlx", "count": 1 } ]
}
```

No custom DLQ envelope is built by the service — the body is exactly the original request, plus headers.

## 7. Internal Components

```mermaid
graph TB
    Consumer[MessageConsumer] --> Validator[RequestValidator]
    Validator --> FileFetcher[FileFetcher]
    FileFetcher --> FileValidator[PdfFileValidator\nexists / non-empty / readable]
    FileValidator --> Detector[ProviderDetector]
    Detector --> Registry[ParserRegistry]
    Registry --> ParserA[Provider A Parser]
    Registry --> ParserB[Provider B Parser]
    Registry --> ParserN[...]
    ParserA --> ResultBuilder[OutcomeBuilder]
    ParserB --> ResultBuilder
    Detector -->|no match| ResultBuilder
    ResultBuilder --> Publisher[MessagePublisher]
    Consumer -.->|technical error: nack requeue=false| DLX{{exam.dlx}}
```

### 7.1 `MessageConsumer`
Consumes from `exam.parse.request` with a configurable `prefetch_count` (default `1`, safe for CPU/IO-bound PDF work). Declares the queue with `x-dead-letter-exchange: exam.dlx` on startup. Manual ack mode: `ack`s only after a successful publish to `exam.parse.response`; `nack`s with `requeue=False` on any technical/structural failure — never auto-ack.

### 7.2 `RequestValidator`
Parses and validates the JSON payload against the schema in §6.1. On failure → `nack(requeue=False)`, dead-lettered.

### 7.3 `FileFetcher`
Abstraction over "get me the bytes for this address." Current implementation: local filesystem read from `fileAddress`. Kept as an interface so a future S3/HTTP implementation doesn't touch the rest of the pipeline.

### 7.4 `PdfFileValidator`
Checks (in order): file exists → file size > 0 → file opens as a valid PDF (readable by the PDF library, has ≥1 page). Any failure here is a **technical error** → `nack(requeue=False)`, dead-lettered (no retry; see §9 for the reasoning).

### 7.5 `ProviderDetector` + `ParserRegistry`
Strategy pattern: each provider implements a common interface, e.g.

```python
class ExamParser(Protocol):
    def matches(self, pdf_text: str, pdf_path: str) -> bool: ...
    def parse(self, pdf_text: str, pdf_path: str) -> ExamResult: ...
```

`ParserRegistry` holds an ordered list of registered `ExamParser` implementations (e.g. via entry points or explicit registration at startup). `ProviderDetector` extracts text once (via the PDF library) and calls `matches()` on each registered parser until one returns `True`. No match → `UNKNOWN_PROVIDER` outcome. Match found → call `.parse()`; an exception there is caught and mapped to `PARSE_ERROR` (business failure, not retried — a parsing bug won't fix itself on retry either).

### 7.6 `OutcomeBuilder`
Builds the §6.2/§6.3 message shape.

### 7.7 `MessagePublisher`
Publishes outcome messages to `exam.parse.response` with `delivery_mode=2` (persistent) and `content_type=application/json`. Does not publish to the DLQ directly — dead-lettering happens at the broker level via `nack` + `exam.dlx` (see §7.1, §5).

## 8. Sequence Diagram

```mermaid
sequenceDiagram
    participant Q as exam.parse.request
    participant C as MessageConsumer
    participant V as RequestValidator
    participant FF as FileFetcher
    participant FV as PdfFileValidator
    participant PD as ProviderDetector
    participant PR as Provider Parser
    participant OB as OutcomeBuilder
    participant P as MessagePublisher
    participant OUT as exam.parse.response
    participant DLX as exam.dlx
    participant DLQ as exam.parse.dlq

    Q->>C: deliver message
    C->>V: validate(payload)
    alt invalid schema
        V-->>C: invalid
        C->>Q: nack(requeue=false)
        Q->>DLX: dead-letter (x-dead-letter-exchange)
        DLX->>DLQ: route
    else valid
        C->>FF: fetch(fileAddress)
        FF->>FV: validate(file)
        alt file missing / empty / unreadable (technical)
            FV-->>C: technical error
            C->>Q: nack(requeue=false), headers: error type/message
            Q->>DLX: dead-letter (x-dead-letter-exchange)
            DLX->>DLQ: route
        else file OK
            FV-->>C: ok
            C->>PD: detect(pdfText)
            alt no provider matched
                PD-->>C: UNKNOWN_PROVIDER
                C->>OB: build(status=FAILED, reason=UNKNOWN_PROVIDER)
            else provider matched
                PD->>PR: parse(pdfText)
                alt parse raises
                    PR-->>PD: exception
                    PD-->>C: PARSE_ERROR
                    C->>OB: build(status=FAILED, reason=PARSE_ERROR)
                else parse ok
                    PR-->>PD: ExamResult
                    PD-->>C: ExamResult
                    C->>OB: build(status=SUCCESS, examResult)
                end
            end
            OB->>P: outcome message
            P->>OUT: publish
            C->>Q: ack
        end
    end
```

## 9. Error Handling Summary

| Failure | Classification | Action |
|---|---|---|
| Malformed / missing required fields in input message | Structural | `nack(requeue=False)` → dead-lettered to `exam.parse.dlq` via `exam.dlx` |
| File not found / empty / unreadable / corrupt PDF | Technical | `nack(requeue=False)` → dead-lettered |
| RabbitMQ connection drop mid-processing | Technical | client auto-reconnect; unacked message is redelivered by the broker once the consumer recovers |
| No provider matched | Business outcome | published to `exam.parse.response` with `status=FAILED, reason=UNKNOWN_PROVIDER` |
| Matched provider's parser raises | Business outcome | published to `exam.parse.response` with `status=FAILED, reason=PARSE_ERROR` |
| Unexpected/unhandled exception anywhere in the pipeline | Technical (safety net) | `nack(requeue=False)` → dead-lettered, full traceback attached as a header |

Rule of thumb used throughout: is this a **data/logic outcome** (nothing to retry — the provider genuinely isn't known, or the PDF genuinely doesn't parse) or a **technical failure** (bad input, broken file, infra issue)? Data/logic → publish to `exam.parse.response`. Technical → dead-letter immediately, no retry. Recovery from a dead-lettered message is expected to happen out of band (fix the file/config, re-submit the request upstream) rather than via automatic redelivery.

## 10. Configuration (Environment Variables)

| Variable | Example | Description | Config class |
|---|---|---|---|
| `RABBITMQ_HOST` | `rabbitmq.default.svc.cluster.local` | Broker host | `RabbitMQConfig` |
| `RABBITMQ_PORT` | `5672` | Broker port | `RabbitMQConfig` |
| `RABBITMQ_USER` | `parser` | Auth user | `RabbitMQConfig` |
| `RABBITMQ_PASS` | *(secret)* | Auth password — sourced from a K8s Secret | `RabbitMQConfig` |
| `QUEUE_PARSE_REQUEST` | `exam.parse.request` | Input queue name | `QueueConfig` |
| `QUEUE_PARSE_RESPONSE` | `exam.parse.response` | Output queue name | `QueueConfig` |
| `QUEUE_PARSE_DLQ` | `exam.parse.dlq` | DLQ name | `QueueConfig` |
| `EXCHANGE_DLX` | `exam.dlx` | Dead-letter exchange name | `QueueConfig` |
| `STORAGE_BASE_PATH` | `data` | Base path for resolving `fileAddress` | `StorageConfig` |
| `PREFETCH_COUNT` | `1` | Consumer QoS | — |
| `LOG_LEVEL` | `INFO` | Python logging level | — |
| `HEALTHCHECK_PORT` | `8080` | Liveness/readiness HTTP port (see §11) | — |

All secrets injected via Kubernetes `Secret` + `envFrom`; non-secret config via `ConfigMap`. `RabbitMQConfig.from_env()` and friends should raise on startup if a required variable is missing, rather than silently defaulting.

## 11. Kubernetes / Containerization Notes

- **Statelessness**: the service holds no processing state at all — every failure is dead-lettered immediately, so pods can be killed/rescheduled freely.
- **Liveness probe**: lightweight HTTP endpoint (separate thread) reporting process health; does not depend on RabbitMQ connectivity (avoids kill-loops during broker restarts).
- **Readiness probe**: reports `ready` only once the RabbitMQ connection/channel is established.
- **Graceful shutdown**: on `SIGTERM`, stop consuming new deliveries, finish the in-flight message, close the channel/connection cleanly, then exit. `terminationGracePeriodSeconds` should exceed the worst-case single-message processing time.
- **Scaling**: horizontally scalable by increasing replica count; RabbitMQ handles fair dispatch across consumers of the same queue given `prefetch_count`.
- **Resource limits**: PDF parsing (esp. if OCR is later added) can be CPU/memory-spiky — set requests/limits accordingly and consider a `PodDisruptionBudget` if throughput matters.

## 12. Open Items / Future Considerations

- Confirm whether `fileAddress` will ever be a remote URI (§3) — affects `FileFetcher` only.
- OCR fallback for scanned (non-text) PDFs is not covered here; current design assumes extractable text.
- Provider parser registration mechanism (explicit list vs. plugin discovery) to be finalized when the first 2 real providers are implemented.
- Metrics/observability (e.g. Prometheus counters for success/failure/DLQ rates) not detailed here — recommended as a fast-follow.
- Retry was deliberately dropped in favor of immediate dead-lettering (simpler, fully stateless). If operational experience shows transient technical failures (e.g. flaky mount) happen often enough to be worth automatic recovery, a TTL+DLX retry hop can be reintroduced later without changing the message contracts.