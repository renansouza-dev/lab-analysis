package com.renansouza.api.pdfservice.documents.web;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import com.renansouza.lab_analysis.api.model.Problem;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestControllerAdvice
class DocumentsExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentsExceptionHandler.class);

    private static Problem toProblem(ProblemDetail pd, WebRequest request) {
        HttpServletRequest req = ((ServletWebRequest) request).getRequest();

        var type = ServletUriComponentsBuilder
                .fromRequestUri(req)
                .replacePath(null)
                .replaceQuery(null)
                .build()
                .toUriString();

        var instance = req.getRequestURI();

        return new Problem()
                .type(type)
                .title(pd.getTitle())
                .status(pd.getStatus())
                .detail(pd.getDetail())
                .instance(instance);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            @NonNull Exception ex,
            Object body,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        if (status.is4xxClientError() && !(ex instanceof DuplicateKeyException)) {
            var req = ((ServletWebRequest) request).getRequest();
            LOG.warn("Request rejected status={} method={} uri={} contentLength={} reason={} cause={}",
                    status.value(), req.getMethod(), req.getRequestURI(), req.getContentLengthLong(),
                    ex.getMessage() == null ? "-" : ex.getMessage().replaceAll("[\\r\\n]+", " "),
                    ex.getCause() == null ? "-" : ex.getCause().getClass().getSimpleName());
        }

        var response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response.getBody() instanceof ProblemDetail problemDetail) {
            return ResponseEntity.status(status)
                    .headers(headers)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(toProblem(problemDetail, request));
        }

        return response;
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Object> handleDuplicateKeyException(DuplicateKeyException ex, WebRequest request) {
        var pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Document already exists and is not processed.");
        return handleExceptionInternal(ex, pd, new HttpHeaders(), HttpStatus.CONFLICT, request);
    }

    @ExceptionHandler(DocumentNotAllowedException.class)
    ResponseEntity<Object> handleDocumentNotAllowedException(DocumentNotAllowedException ex, WebRequest request) {
        var pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        return handleExceptionInternal(ex, pd, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        LOG.error("Unexpected error", ex);
        var pd = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error.");
        return handleExceptionInternal(ex, pd, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

}
