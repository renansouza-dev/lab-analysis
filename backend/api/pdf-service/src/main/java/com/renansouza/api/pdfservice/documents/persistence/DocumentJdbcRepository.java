package com.renansouza.api.pdfservice.documents.persistence;

import com.renansouza.api.pdfservice.documents.models.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentJdbcRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentJdbcRepository.class);
    private final JdbcTemplate jdbcTemplate;

    public DocumentJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(Document document) {
        int rowsAffected = jdbcTemplate.update(
                "INSERT INTO documents (id, filename, original_filename, outbox_status) VALUES (?, ?, ?, ?)",
                document.id(),
                document.filename(),
                document.originalFilename(),
                document.outboxStatus().name()
        );

        LOGGER.debug("Document saved with {} rows affected and id of {}", rowsAffected, document.id());
    }

}
