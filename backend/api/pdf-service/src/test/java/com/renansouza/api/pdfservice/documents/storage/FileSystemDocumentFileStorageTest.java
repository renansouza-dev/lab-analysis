package com.renansouza.api.pdfservice.documents.storage;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentStorageException;
import io.micrometer.observation.ObservationRegistry;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class FileSystemDocumentFileStorageTest {

    private static final byte[] PDF =
            "%PDF-1.7\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private static MockMultipartFile pdf() {
        return new MockMultipartFile(
                "file",
                "original.pdf",
                MediaType.APPLICATION_PDF_VALUE,
                PDF
        );
    }

    private static FileSystemDocumentFileStorage storageAt(Path dir) {
        return new FileSystemDocumentFileStorage(new StorageProperties(dir), ObservationRegistry.NOOP);
    }

    @Test
    void constructorCreatesMissingNestedDirectory(@TempDir Path tmp) {
        var target = tmp.resolve("a/b/documents");

        storageAt(target);

        assertThat(target).isDirectory();
    }

    @Test
    void constructorAcceptsExistingDirectory(@TempDir Path tmp) {
        assertThatCode(() -> storageAt(tmp)).doesNotThrowAnyException();
    }

    @Test
    void constructorNormalizesPath(@TempDir Path tmp) {
        storageAt(tmp.resolve("a").resolve("..").resolve("docs"));

        assertThat(tmp.resolve("docs")).isDirectory();
        assertThat(tmp.resolve("a")).doesNotExist();
    }

    @Test
    void constructorFailsWhenPathIsARegularFile(@TempDir Path tmp) throws IOException {
        var file = Files.writeString(tmp.resolve("not-a-dir"), "x");

        assertThatThrownBy(() -> storageAt(file))
                .isInstanceOf(java.io.UncheckedIOException.class)
                .hasMessageContaining("Cannot create storage directory")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    void saveWritesContentUnderGeneratedName(@TempDir Path tmp) {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var storage = storageAt(tmp);

        storage.save(filename, pdf());

        assertThat(tmp.resolve(filename)).hasBinaryContent(PDF);
    }

    @Test
    void saveIgnoresTheClientFilename(@TempDir Path tmp) throws IOException {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var storage = storageAt(tmp);

        storage.save(filename, pdf());

        try (Stream<Path> files = Files.list(tmp)) {
            assertThat(files.map(path -> path.getFileName().toString()))
                    .containsExactly(filename);
        }
    }

    @Test
    void saveKeepsDifferentIdsInSeparateFiles(@TempDir Path tmp) {
        var storage = storageAt(tmp);
        var first = RandomStringUtils.insecure().nextAlphanumeric(64);
        var second = RandomStringUtils.insecure().nextAlphanumeric(64);

        storage.save(first, pdf());
        storage.save(second, pdf());

        assertThat(tmp.resolve(first)).hasBinaryContent(PDF);
        assertThat(tmp.resolve(second)).hasBinaryContent(PDF);
    }

    @Test
    void saveWrapsIoFailureInDocumentStorageException(@TempDir Path tmp) throws IOException {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var file = mock(MultipartFile.class);

        when(file.getInputStream()).thenThrow(new IOException("disk full"));

        var storage = storageAt(tmp);

        assertThatThrownBy(() -> storage.save(filename, file))
                .isInstanceOf(DocumentStorageException.class)
                .hasMessageContaining(filename)
                .hasRootCauseMessage("disk full");

        assertThat(tmp.resolve(filename)).doesNotExist();

        try (Stream<Path> files = Files.list(tmp)) {
            assertThat(files)
                    .noneMatch(path -> path.getFileName().toString()
                            .startsWith(filename + "."));
        }
    }

    @Test
    void deleteRemovesTheStoredFile(@TempDir Path tmp) {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var storage = storageAt(tmp);

        storage.save(filename, pdf());
        storage.delete(filename);

        assertThat(tmp.resolve(filename)).doesNotExist();
    }

    @Test
    void deleteQuietlyRemovesTheStoredFile(@TempDir Path tmp) {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var storage = storageAt(tmp);

        storage.save(filename, pdf());
        storage.deleteQuietly(filename);

        assertThat(tmp.resolve(filename)).doesNotExist();
    }

    @Test
    void deleteQuietlyIgnoresAMissingFile(@TempDir Path tmp) {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);

        assertThatCode(() -> storageAt(tmp).deleteQuietly(filename)).doesNotThrowAnyException();
    }

    @Test
    void deleteQuietlySwallowsIoFailures(@TempDir Path tmp) throws IOException {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);
        var blocking = Files.createDirectory(tmp.resolve(filename + ".pdf"));
        Files.writeString(blocking.resolve("child.txt"), "x");

        assertThatCode(() -> storageAt(tmp).deleteQuietly(filename)).doesNotThrowAnyException();

        assertThat(blocking).isDirectory();
        assertThat(blocking.resolve("child.txt")).exists();
    }

    @Test
    void deleteThrowsDocumentStorageExceptionWhenFileCannotBeDeleted(@TempDir Path tmp) throws IOException {
        var filename = RandomStringUtils.insecure().nextAlphanumeric(64);

        var blocking = Files.createDirectory(tmp.resolve(filename));
        Files.writeString(blocking.resolve("child.txt"), "x");

        var storage = storageAt(tmp);

        assertThatThrownBy(() -> storage.delete(filename))
                .isInstanceOf(DocumentStorageException.class)
                .hasMessageContaining(filename)
                .hasCauseInstanceOf(IOException.class);
    }

}