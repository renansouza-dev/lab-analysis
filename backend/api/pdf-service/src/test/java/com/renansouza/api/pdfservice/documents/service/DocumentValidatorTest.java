package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class DocumentValidatorTest {

    private static final String VALID_PDF_HEADER = "%PDF-1.7\n%%EOF";

    private static MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "any.pdf", MediaType.APPLICATION_PDF_VALUE, content);
    }

    private static MockMultipartFile file(String filename, String contentType, byte[] content) {
        return new MockMultipartFile("file", filename, contentType, content);
    }

    @Test
    void validPdfIsAccepted() {
        var file = file(VALID_PDF_HEADER.getBytes(StandardCharsets.US_ASCII));

        DocumentValidator.validatePdf(file);
    }

    @Test
    void nullFileIsRejected() {
        assertThatThrownBy(() -> DocumentValidator.validatePdf(null))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("File has no content.");
    }

    @Test
    void emptyFileIsRejected() {
        assertThatThrownBy(() -> DocumentValidator.validatePdf(file(new byte[0])))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("File has no content.");
    }

    @Test
    void fileContainingOnlySignatureIsRejected() {
        var file = file("%PDF-".getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("Invalid PDF header");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "%PDF",
            "PDF-1.7",
            "%pdf-1.7",
            " %PDF-1.7",
            "%PDF1.7",
            "%PDF17",
            "%PDF-a.7",
            "%PDF-1.a",
            "hello world"
    })
    void invalidPdfHeaderIsRejected(String content) {
        var file = file(content.getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("Invalid PDF header");
    }

    @Test
    void uppercasePdfExtensionIsAccepted() {
        var file = file("document.PDF", MediaType.APPLICATION_PDF_VALUE, VALID_PDF_HEADER.getBytes(StandardCharsets.US_ASCII));

        DocumentValidator.validatePdf(file);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "document.txt",
            "document.pdf.txt",
            "document",
    })
    void invalidPdfExtensionIsRejected(String filename) {
        var file = file(filename, MediaType.APPLICATION_PDF_VALUE, VALID_PDF_HEADER.getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("extension");
    }

    @Test
    void nullFilenameIsRejected() {
        MultipartFile file = mock(MultipartFile.class);

        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn(null);

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("Invalid file content type.");
    }

    static Stream<String> nullOrBlankContentTypes() {
        return Stream.of(null, "", " ", "\t");
    }

    @ParameterizedTest
    @MethodSource("nullOrBlankContentTypes")
    void nullOrBlankContentTypeIsRejected(String contentType) throws IOException {
        MultipartFile file = mock(MultipartFile.class);

        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("document.pdf");
        when(file.getContentType()).thenReturn(contentType);

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("content type");

        verify(file, never()).getInputStream();
    }

    @Test
    void invalidContentTypeIsRejected() throws IOException {
        MultipartFile file = mock(MultipartFile.class);

        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("document.pdf");
        when(file.getContentType()).thenReturn("not a valid media type");

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("content type");

        verify(file, never()).getInputStream();
    }

    @Test
    void nonPdfContentTypeIsRejected() throws IOException {
        MultipartFile file = mock(MultipartFile.class);

        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("document.pdf");
        when(file.getContentType()).thenReturn("text/plain");

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("content type");

        verify(file, never()).getInputStream();
    }

    @Test
    void invalidContentIsRejectedEvenWhenContentTypeIsPdf() {
        var file = file("document.pdf", MediaType.APPLICATION_PDF_VALUE, "plain text".getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasMessageContaining("Invalid PDF header");
    }

    @Test
    void wrapsReadFailureInDocumentNotAllowedException() throws IOException {
        MultipartFile file = mock(MultipartFile.class);

        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("document.pdf");
        when(file.getContentType()).thenReturn("application/pdf");
        when(file.getInputStream())
                .thenThrow(new IOException("read failed"));

        assertThatThrownBy(() -> DocumentValidator.validatePdf(file))
                .isInstanceOf(DocumentNotAllowedException.class)
                .hasRootCauseMessage("read failed");
    }

}
