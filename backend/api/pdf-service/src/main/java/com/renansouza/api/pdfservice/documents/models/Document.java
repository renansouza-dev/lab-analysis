package com.renansouza.api.pdfservice.documents.models;

import java.util.UUID;

public record Document(
        UUID id,
        String filename,
        String originalFilename,
        OutboxStatus outboxStatus
) {

    public Document(String filename, String originalFilename) {
        this(
                UUID.randomUUID(),
                filename + ".pdf",
                originalFilename.substring(0, Math.min(originalFilename.length(), 255)),
                OutboxStatus.STORED
        );
    }

}