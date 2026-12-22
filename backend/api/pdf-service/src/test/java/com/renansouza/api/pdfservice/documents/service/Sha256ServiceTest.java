package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import com.renansouza.api.pdfservice.documents.exceptions.DocumentStorageException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class Sha256ServiceTest {

    private final Sha256Service service = new Sha256Service();

    @Test
    void hashReturnsCorrectSha256Hash() throws Exception {
        var content = "Hello world".getBytes(StandardCharsets.UTF_8);
        var file = new MockMultipartFile("file", "test.pdf", "application/pdf", content);

        var expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));

        assertThat(service.hash(file)).isEqualTo(expected);
    }

    @Test
    void hashReturnsCorrectHashForEmptyFile() throws Exception {
        var file = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);
        var expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new byte[0]));

        assertThat(service.hash(file)).isEqualTo(expected);
    }

    @Test
    void hashWrapsIOExceptionInDocumentStorageException() throws IOException {
        var file = mock(MultipartFile.class);
        var ioException = new DocumentStorageException("Read failed", null);

        when(file.getInputStream()).thenThrow(ioException);

        assertThatThrownBy(() -> service.hash(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessage("Could not calculate document hash")
                .hasCause(ioException);
    }

}
