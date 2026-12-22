package com.renansouza.api.pdfservice.documents.web;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import com.renansouza.lab_analysis.api.model.Problem;
import org.apache.tomcat.util.http.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class DocumentsExceptionHandlerTest {

    public static final String PATH = "/v1/documents";
    public static final String HOST = "http://localhost:8080";

    private TestableDocumentsExceptionHandler handler;
    private WebRequest request;

    @BeforeEach
    void setUp() {
        handler = new TestableDocumentsExceptionHandler();
        MockHttpServletRequest servletRequest = new MockHttpServletRequest(Method.POST, PATH);
        servletRequest.setServerName("localhost");
        servletRequest.setServerPort(8080);
        servletRequest.setQueryString("ignored=true");
        request = new ServletWebRequest(servletRequest);
    }

    @Test
    void duplicateDocumentReturnsConflictProblem() {
        var ex = mock(DuplicateKeyException.class);
        when(ex.getCause()).thenReturn(new Throwable("\nkey duplicate"));

        var response = handler.handleDuplicateKeyException(ex, request);

        assertProblemResponse(
                response,
                HttpStatus.CONFLICT,
                "Document already exists and is not processed."
        );
    }

    @Test
    void documentNotAllowedReturnsUnsupportedMediaTypeProblem() {
        var ex = mock(DocumentNotAllowedException.class);
        when(ex.getMessage()).thenReturn("PDF documents only.");

        var response = handler.handleDocumentNotAllowedException(ex, request);

        assertProblemResponse(
                response,
                HttpStatus.BAD_REQUEST,
                "PDF documents only."
        );
    }

    @Test
    void unexpectedExceptionReturnsInternalServerErrorProblem() {
        var ex = new RuntimeException("Sensitive internal details");

        var response = handler.handleUnexpected(ex, request);

        assertProblemResponse(
                response,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Unexpected error."
        );
    }

    @Test
    void handleExceptionInternalReturnsOriginalResponseWhenBodyIsNotProblemDetail() {
        var ex = new RuntimeException("Test exception");
        var headers = new HttpHeaders();
        headers.add("X-Test", "preserved");

        var response = handler.handleExceptionInternalForTest(
                ex,
                "plain response body",
                headers,
                HttpStatus.BAD_REQUEST,
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo("plain response body");
        assertThat(response.getHeaders().getFirst("X-Test")).isEqualTo("preserved");
        assertThat(response.getHeaders().getContentType()).isNotEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private void assertProblemResponse(ResponseEntity<Object> response, HttpStatus expectedStatus, String expectedDetail) {
        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isInstanceOf(Problem.class);

        var problem = (Problem) Objects.requireNonNull(response.getBody());

        assertThat(problem.getStatus()).isEqualTo(expectedStatus.value());
        assertThat(problem.getDetail()).isEqualTo(expectedDetail);
        assertThat(problem.getInstance()).isEqualTo(PATH);
        assertThat(problem.getType()).isEqualTo(HOST);
    }

    /**
     * Exposes the protected method so its non-ProblemDetail branch can be tested directly.
     */
    private static class TestableDocumentsExceptionHandler extends DocumentsExceptionHandler {

        public ResponseEntity<Object> handleExceptionInternalForTest(
                Exception ex,
                Object body,
                HttpHeaders headers,
                org.springframework.http.HttpStatusCode status,
                WebRequest request) {

            return super.handleExceptionInternal(ex, body, headers, status, request);
        }

    }

}
