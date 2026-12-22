package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import com.renansouza.api.pdfservice.documents.models.Document;
import com.renansouza.api.pdfservice.documents.persistence.DocumentJdbcRepository;
import com.renansouza.api.pdfservice.documents.storage.DocumentFileStorage;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class DocumentsServiceImplTest {

    private static final byte[] PDF = "%PDF-1.7\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Mock
    DocumentFileStorage storage;

    @Mock
    DocumentJdbcRepository repository;

    @Mock
    Sha256Service sha256Service;

    @Mock
    PlatformTransactionManager transactionManager;

    DocumentsServiceImpl service;

    // Simulates the transaction manager finishing the transaction
    private static void complete(int status) {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(synchronization -> synchronization.afterCompletion(status));
    }

    private static MockMultipartFile pdf() {
        return new MockMultipartFile("file", "original.pdf", MediaType.APPLICATION_PDF_VALUE, PDF);
    }

    static Stream<Arguments> rejectedFiles() {
        return Stream.of(
                Arguments.of(Named.of("not a pdf",
                        new MockMultipartFile("file", "a.pdf", MediaType.APPLICATION_PDF_VALUE, "plain text".getBytes()))),
                Arguments.of(Named.of("empty file",
                        new MockMultipartFile("file", "a.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]))),
                Arguments.of(Named.of("null file", null)));
    }

    static Stream<RuntimeException> storageFailures() {
        return Stream.of(
                new UncheckedIOException(new IOException("disk full")),
                new IllegalStateException("unexpected"));
    }

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        service = new DocumentsServiceImpl(new TransactionTemplate(transactionManager), storage, repository, sha256Service);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void storesFileAndMetadataAndReturnsTheSameId() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        var file = pdf();

        service.storeDocument(file);

        var captor = ArgumentCaptor.forClass(Document.class);
        verify(sha256Service).hash(any(MultipartFile.class));
        verify(storage).save(anyString(), any(MultipartFile.class));
        verify(repository).save(captor.capture());
        verify(transactionManager).commit(any());
    }

    @Test
    void savesMetadataBeforeFile() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));

        service.storeDocument(pdf());

        InOrder inOrder = inOrder(sha256Service, storage, repository);
        inOrder.verify(sha256Service).hash(any(MultipartFile.class));
        inOrder.verify(repository).save(any(Document.class));
        inOrder.verify(storage).save(anyString(), any());
        verify(transactionManager).commit(any());
    }

    @ParameterizedTest
    @MethodSource("rejectedFiles")
    void rejectedFileThrowsAndTouchesNothing(MultipartFile file) {
        assertThatThrownBy(() -> service.storeDocument(file)).isInstanceOf(DocumentNotAllowedException.class);

        verifyNoInteractions(storage, repository);
    }

    @Test
    void storageFailurePropagatesAfterMetadataInsert() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        doThrow(new UncheckedIOException(new IOException("disk full"))).when(storage).save(any(), any());

        MockMultipartFile pdf = pdf();
        assertThatThrownBy(() -> service.storeDocument(pdf)).isInstanceOf(UncheckedIOException.class);

        verify(repository).save(any(Document.class));
        verify(transactionManager).rollback(any());
    }

    @Test
    void duplicateKeyPropagatesAndFileIsNotWritten() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        doThrow(new DuplicateKeyException("duplicate")).when(repository).save(any(Document.class));

        MockMultipartFile pdf = pdf();
        assertThatThrownBy(() -> service.storeDocument(pdf)).isInstanceOf(DuplicateKeyException.class);

        verifyNoInteractions(storage);
        verify(transactionManager).rollback(any());
    }

    @Test
    void registersExactlyOneCleanupSynchronization() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        service.storeDocument(pdf());

        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
        verify(transactionManager).commit(any());
    }

    @Test
    void fileIsDeletedAfterConfirmedRollback() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));

        service.storeDocument(pdf());

        complete(TransactionSynchronization.STATUS_ROLLED_BACK);

        verify(storage).deleteQuietly(anyString());
        verify(transactionManager).commit(any());
    }

    @Test
    void fileIsKeptAfterCommit() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        service.storeDocument(pdf());

        complete(TransactionSynchronization.STATUS_COMMITTED);

        verify(storage, never()).deleteQuietly(any());
        verify(transactionManager).commit(any());
    }

    @Test
    void fileIsKeptWhenTheOutcomeIsUnknown() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        service.storeDocument(pdf());

        complete(TransactionSynchronization.STATUS_UNKNOWN);

        verify(storage, never()).deleteQuietly(any());
        verify(transactionManager).commit(any());
    }

    @ParameterizedTest
    @MethodSource("storageFailures")
    void failedWritePropagatesAndTheRollbackRemovesThePartialFile(RuntimeException failure) {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        doThrow(failure).when(storage).save(any(), any());

        assertThatThrownBy(() -> service.storeDocument(pdf())).isSameAs(failure);
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);

        var captor = ArgumentCaptor.forClass(Document.class);
        verify(repository).save(captor.capture());
        verify(storage).deleteQuietly(captor.getValue().filename());
        verify(transactionManager).rollback(any());
    }

    @Test
    void noCleanupIsRegisteredWhenTheInsertFails() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        doThrow(new DuplicateKeyException("duplicate")).when(repository).save(any(Document.class));

        MockMultipartFile pdf = pdf();
        assertThatThrownBy(() -> service.storeDocument(pdf)).isInstanceOf(DuplicateKeyException.class);

        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        verifyNoInteractions(storage);
        verify(transactionManager).rollback(any());
    }

    @Test
    void withoutAnActiveTransactionItFailsBeforeWritingTheFile() {
        when(sha256Service.hash(any())).thenReturn(RandomStringUtils.insecure().nextAlphanumeric(64));
        TransactionSynchronizationManager.clearSynchronization();

        MockMultipartFile pdf = pdf();
        assertThatThrownBy(() -> service.storeDocument(pdf)).isInstanceOf(IllegalStateException.class);

        verify(storage, never()).save(any(), any());
        verify(transactionManager).rollback(any());
    }

    @Test
    void dataIntegrityViolationIsTranslatedToDuplicateDocumentException() {
        when(sha256Service.hash(any())).thenReturn("a".repeat(64));

        var cause = new DuplicateKeyException("duplicate key");
        doThrow(cause).when(repository).save(any(Document.class));

        MockMultipartFile pdf = pdf();
        assertThatThrownBy(() -> service.storeDocument(pdf))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessage(cause.getMessage());

        verify(repository).save(any(Document.class));
        verifyNoInteractions(storage);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        verify(transactionManager).rollback(any());
    }

}
