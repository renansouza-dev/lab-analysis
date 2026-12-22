package com.renansouza.api.pdfservice.documents.persistence;

import com.renansouza.api.pdfservice.documents.models.Document;
import com.renansouza.api.pdfservice.documents.models.OutboxStatus;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@JdbcTest(properties = "spring.datasource.url=jdbc:h2:mem:documents-jdbc-test;DB_CLOSE_DELAY=-1")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(DocumentJdbcRepository.class)
@Tag("slice-jdbc")
class DocumentJdbcRepositoryTest {

    @Autowired
    DocumentJdbcRepository repository;

    @Autowired
    JdbcTemplate jdbc;

    private static Document document(OutboxStatus status) {
        var hash = RandomStringUtils.insecure().nextAlphanumeric(64);
        return new Document(UUID.randomUUID(), hash + ".pdf", "original.pdf", status);
    }

    private <T> T column(String name, UUID id, Class<T> type) {
        return jdbc.queryForObject("SELECT " + name + " FROM documents WHERE id = ?", type, id);
    }

    @Test
    void savePersistsAllFieldsAndSetsCreatedAt() {
        var hash = RandomStringUtils.insecure().nextAlphanumeric(64);
        var document = new Document(hash, "original.pdf");

        repository.save(document);

        assertThat(column("id", document.id(), String.class)).isNotNull();
        assertThat(column("filename", document.id(), String.class)).isEqualTo(document.filename());
        assertThat(column("original_filename", document.id(), String.class)).isEqualTo("original.pdf");
        assertThat(column("attempts", document.id(), Integer.class)).isEqualTo(0);
        assertThat(column("outbox_status", document.id(), String.class)).isEqualTo("STORED");
        assertThat(column("created_at", document.id(), Timestamp.class)).isNotNull();
        assertThat(column("next_attempt_at", document.id(), Timestamp.class)).isNotNull();
        assertThat(column("updated_at", document.id(), Timestamp.class)).isNull();
    }

    @Test
    void duplicateIdThrowsDuplicateKeyException() {
        var hash = RandomStringUtils.insecure().nextAlphanumeric(64);
        var document = new Document(hash, "a.pdf");
        repository.save(document);

        assertThatThrownBy(() -> repository.save(document)).isInstanceOf(DuplicateKeyException.class);
    }

    // Guards against the enum drifting from the CHECK constraint
    @ParameterizedTest
    @EnumSource(OutboxStatus.class)
    void everyOutboxStatusIsAcceptedByTheCheckConstraint(OutboxStatus status) {
        var document = document(status);

        repository.save(document);

        assertThat(column("outbox_status", document.id(), String.class)).isEqualTo(status.name());
    }

    @Test
    void unknownOutboxStatusIsRejectedByTheCheckConstraint() {
        var id = UUID.randomUUID();

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO documents (id, filename, original_filename, outbox_status) VALUES (?, ?, ?, ?)",
                id, id + ".pdf", "a.pdf", "INVALID"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

}