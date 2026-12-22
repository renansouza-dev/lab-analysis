package com.renansouza.api.pdfservice.documents.exceptions;

public class DocumentNotAllowedException extends RuntimeException {

    public DocumentNotAllowedException(String message) {
        super(message);
    }

    public DocumentNotAllowedException(String message, Throwable cause) {
        super(message, cause);
    }

}
