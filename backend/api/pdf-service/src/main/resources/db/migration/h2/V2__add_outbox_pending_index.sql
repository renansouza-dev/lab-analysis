-- h2/V2
-- H2 has no partial indexes: same columns, no WHERE (only used by tests)
CREATE INDEX IX_DOCUMENTS_OUTBOX_PENDING ON DOCUMENTS (NEXT_ATTEMPT_AT, CREATED_AT);