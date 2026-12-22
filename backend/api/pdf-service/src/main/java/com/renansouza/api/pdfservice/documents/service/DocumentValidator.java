package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

public final class DocumentValidator {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentValidator.class);
    private static final byte[] PDF_SIGNATURE = {'%', 'P', 'D', 'F', '-'};
    private static final int MINIMUM_HEADER_LENGTH = 8;

    private DocumentValidator() {
    }

    /**
     * True when the part is declared as {@code application/pdf} AND its bytes carry the PDF signature. Both checks are
     * required:
     * <ul>
     *   <li>The header is cheap and rejects grossly wrong clients before we read the body.</li>
     *   <li>The bytes cannot be spoofed, so a header-only check is not enough.</li>
     * </ul>
     */
    public static void validatePdf(MultipartFile file) {
        hasContent(file);
        hasPdfContentType(file);
        hasPdfExtension(file);
        hasPdfContent(file);
    }

    private static void hasContent(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new DocumentNotAllowedException("File has no content.");
        }

        LOGGER.debug("File {} has passed content validation", file.getOriginalFilename());
    }

    private static void hasPdfExtension(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.toLowerCase().endsWith(".pdf")) {
            throw new DocumentNotAllowedException("Invalid file extension.");
        }

        LOGGER.debug("File {} has passed extension validation", file.getOriginalFilename());
    }

    private static void hasPdfContentType(MultipartFile file) {
        var declared = file.getContentType();
        if (declared == null || declared.isBlank()) {
            throw new DocumentNotAllowedException("Invalid file content type.");
        }

        try {
            if (!MediaType.APPLICATION_PDF.equalsTypeAndSubtype(MediaType.parseMediaType(declared))) {
                throw new DocumentNotAllowedException("Invalid file content type.");
            }
        } catch (InvalidMediaTypeException e) {
            throw new DocumentNotAllowedException("Invalid file content type.", e);
        }

        LOGGER.debug("File {} has passed content-type validation", file.getOriginalFilename());
    }

    private static void hasPdfContent(MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(MINIMUM_HEADER_LENGTH);

            if (header.length < MINIMUM_HEADER_LENGTH || !startsWithSignature(header) || !isValidPdfVersion(header)) {
                throw new DocumentNotAllowedException("Invalid PDF header.");
            }
        } catch (IOException e) {
            throw new DocumentNotAllowedException("Could not read uploaded file.", e);
        }

        LOGGER.debug("File {} has passed as pdf content validation", file.getOriginalFilename());
    }

    private static boolean startsWithSignature(byte[] header) {
        for (int i = 0; i < PDF_SIGNATURE.length; i++) {
            if (header[i] != PDF_SIGNATURE[i]) {
                return false;
            }
        }

        return true;
    }

    private static boolean isValidPdfVersion(byte[] header) {
        return header[5] >= '0' && header[5] <= '9'
                && header[6] == '.'
                && header[7] >= '0' && header[7] <= '9';
    }

}
