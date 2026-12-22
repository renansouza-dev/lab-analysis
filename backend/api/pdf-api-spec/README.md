# pdf-api-spec

OpenAPI contract of the Documents API. This module has no Java code: it only packages the
specification as a jar so other modules can depend on a versioned contract.

```
src/main/resources/openapi/documents-api.yaml
```

## Contract summary

OpenAPI 3.0.3, one operation:

### `POST v1/documents` (`uploadDocument`)

Uploads a PDF document as `multipart/form-data`.

| Part | Type | Required | Notes |
|---|---|---|---|
| `file` | binary | yes | PDF file, up to 10 MB |

| Status | Meaning | Body |
|---|---|---|
| `202` | Document stored | none; No `Location` header with the URI of the document |
| `400` | Bad request (for example, missing `file` part) | `Problem` |
| `409` | Conflict (for same file) | `Problem` |
| `413` | File too large | `Problem` |
| `415` | The request is not `multipart/form-data` | `Problem` |
| `500` | Unexpected error | `Problem` |

The `Problem` schema follows RFC 7807 (`type`, `title`, `status`, `detail`, `instance`) and is served
as `application/problem+json`.

The declared part content type (`application/pdf`) is validated.

## How the service consumes it

1. `mvn install` on this module produces `pdf-api-spec-<version>.jar`.
2. `pdf-service` unpacks `openapi/*.yaml` from that jar into `target/spec` (`maven-dependency-plugin`,
   `generate-sources` phase).
3. `openapi-generator-maven-plugin` generates the Spring interfaces and models from it
   (`interfaceOnly`), and the service's controller implements `DocumentsApi`.

## Changing the contract

1. Edit `documents-api.yaml`.
2. Rebuild from the repository root so the service sees the new jar:

   ```bash
   mvn clean install -DskipTests
   ```

3. Update the controller and the tests that no longer match the generated interface.

Guidelines:

- Keep error responses on the shared `Problem` schema.
- Adding an optional field or a new response is backward compatible. Removing or renaming something,
  or changing a status code, is a breaking change: bump the module version accordingly.
- Keep the limits documented here (for example, the 10 MB file size) in line with the service
  configuration.

## Known issues

- The `servers` entry is `http://localhost:8080/v1`, but the service currently answers on
  `/documents`, without the `/v1` prefix. Align one of them before generating external clients.
- The file size limit is documented as 10,000,000 bytes, while the service is configured with
  `10MB` (10,485,760 bytes).