package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.models.Document;
import com.renansouza.api.pdfservice.documents.persistence.DocumentJdbcRepository;
import com.renansouza.api.pdfservice.documents.storage.DocumentFileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.Objects;

@Service
public class DocumentsServiceImpl implements DocumentsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentsServiceImpl.class);
    private final TransactionTemplate transactionTemplate;
    private final DocumentJdbcRepository repository;
    private final DocumentFileStorage storage;
    private final Sha256Service sha256Service;

    public DocumentsServiceImpl(
            TransactionTemplate transactionTemplate,
            DocumentFileStorage storage,
            DocumentJdbcRepository repository,
            Sha256Service sha256Service) {
        this.transactionTemplate = transactionTemplate;
        this.storage = storage;
        this.repository = repository;
        this.sha256Service = sha256Service;
    }

    /**
     * Validates and stores a PDF document.
     *
     * <p>Calculates the document's SHA-256 hash, persists its metadata, and
     * stores its file content. If the database transaction rolls back, a cleanup callback attempts to remove the
     * associated file.
     *
     * @param file the PDF file to validate and store.
     */
    @Override
    public void storeDocument(MultipartFile file) {
        DocumentValidator.validatePdf(file);

        var contentSha256 = sha256Service.hash(file);
        var document = new Document(contentSha256, Objects.requireNonNull(file.getOriginalFilename()));

        transactionTemplate.executeWithoutResult(status -> {
            try {
                repository.save(document);
            } catch (DuplicateKeyException e) {
                LOGGER.info("Duplicate document rejected sha256={}", contentSha256);
                throw e;
            }

            // Must stay inside the transaction: registering a synchronization needs one active.
            registerFileCleanupOnRollback(document.filename(), contentSha256, file.getSize());
            storage.save(document.filename(), file);
        });
    }

    /**
     * Registers a transaction synchronization that attempts to delete the stored document file if the current
     * transaction rolls back.
     *
     * @param filename  the identifier of the document file to commit or delete on rollback.
     * @param sha256    the content sha256 of the document file to commit or delete on rollback.
     * @param sizeBytes the size of the document file to commit.
     * @throws IllegalStateException if transaction synchronization cannot be registered.
     */
    private void registerFileCleanupOnRollback(String filename, String sha256, long sizeBytes) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                switch (status) {
                    case STATUS_COMMITTED -> LOGGER.info("Document accepted sha256={} sizeBytes={}", sha256, sizeBytes);
                    case STATUS_ROLLED_BACK -> storage.deleteQuietly(filename);
                    default -> LOGGER.error("Transaction outcome unknown, file may be orphaned sha256={}", sha256);
                }
            }
        });
    }

}
