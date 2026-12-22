package com.renansouza.api.pdfservice.documents.web;

import com.renansouza.api.pdfservice.documents.logging.TraceIdHeaderFilter;
import com.renansouza.api.pdfservice.documents.service.DocumentsService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = DocumentsController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = TraceIdHeaderFilter.class))
@Tag("slice-web")
class DocumentsControllerTest {

    private static final String URL = "/v1/documents";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    DocumentsService service;

    private static MockMultipartFile pdf() {
        return new MockMultipartFile(
                "file", "sample.pdf", MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.7\n%%EOF".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void validPdfReturns202WithNoLocation() throws Exception {
        doNothing().when(service).storeDocument(any(MultipartFile.class));

        mockMvc.perform(multipart(URL).file(pdf()))
                .andExpect(status().isAccepted());

        verify(service).storeDocument(any());
    }

    @Test
    void missingFilePartReturns400Problem() throws Exception {
        mockMvc.perform(multipart(URL))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(service);
    }

    @Test
    void fileTooLargeReturns413Problem() throws Exception {
        doThrow(new MaxUploadSizeExceededException(10_000_000)).when(service).storeDocument(any(MultipartFile.class));

        mockMvc.perform(multipart(URL).file(pdf()))
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    void nonMultipartRequestReturns415Problem() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(415));

        verifyNoInteractions(service);
    }

    @Test
    void storageFailureReturns500Problem() throws Exception {
        doThrow(new UncheckedIOException(new IOException("disk full"))).when(service).storeDocument(any(MultipartFile.class));

        mockMvc.perform(multipart(URL).file(pdf()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("Unexpected error."));
    }

    @Test
    void nonPdfRejectedByServiceReturns415Problem() throws Exception {
        doThrow(new ErrorResponseException(HttpStatus.UNSUPPORTED_MEDIA_TYPE)).when(service).storeDocument(any(MultipartFile.class));

        var txt = new MockMultipartFile("file", "note.txt", MediaType.TEXT_PLAIN_VALUE,
                "hello".getBytes());

        mockMvc.perform(multipart(URL).file(txt))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

}