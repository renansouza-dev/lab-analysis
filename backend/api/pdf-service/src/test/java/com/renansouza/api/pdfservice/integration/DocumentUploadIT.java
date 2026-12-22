package com.renansouza.api.pdfservice.integration;

import com.renansouza.api.pdfservice.Application;
import com.renansouza.api.pdfservice.documents.models.Document;
import com.renansouza.api.pdfservice.documents.persistence.DocumentJdbcRepository;
import com.renansouza.api.pdfservice.documents.storage.DocumentFileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of {@code POST /v1/documents} against a real Postgres.
 *
 * <p>Runs under Failsafe ({@code *IT}) and needs a Docker daemon. The class must not be
 * {@code @Transactional}: the rollback assertions rely on the service's own transaction.
 *
 * <p>The 202 response carries no document id, so documents are located through the SHA-256 of the
 * uploaded content instead of the {@code Location} header.
 */
@SpringBootTest(classes = Application.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
@Tag("e2e")
class DocumentUploadIT {

    private static final String URL = "/v1/documents";
    private static final int MAX_UPLOAD_BYTES = 10 * 1024 * 1024;
    private static final int ENVELOPE_HEADROOM = 1024;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine");

    @TempDir
    static Path storageDir;

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        registry.add("app.storage.directory", () -> storageDir.toString());
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    DocumentFileStorage storage;

    @MockitoSpyBean
    DocumentJdbcRepository repository;

    @BeforeEach
    void cleanUp() throws IOException {
        jdbc.update("DELETE FROM documents");
        for (var file : filesOnDisk()) {
            Files.delete(file);
        }
    }

    @Nested
    @DisplayName("202 Accepted - " + URL)
    class Accepted {

        @Test
        void validPdfReturns202WithoutBody() throws Exception {
            mockMvc.perform(multipart(URL).file(pdf(pdfBytes("valid"))))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
        }

        @Test
        void acceptedUploadIsPersistedAsStored() throws Exception {
            var bytes = pdfBytes("metadata");

            mockMvc.perform(multipart(URL).file(pdf("exam.pdf", bytes)))
                    .andExpect(status().isAccepted());

            var row = row(idOf(bytes));
            assertThat(row.get("id")).isNotNull().isInstanceOf(UUID.class);
            assertThat(row.get("filename")).isNotNull().isInstanceOf(String.class);
            assertThat(row.get("original_filename")).isEqualTo("exam.pdf");
            assertThat(row.get("attempts")).isEqualTo(0);
            assertThat(row.get("outbox_status")).isEqualTo("STORED");
            assertThat(row.get("created_at")).isInstanceOf(Timestamp.class);
            assertThat(row.get("next_attempt_at")).isInstanceOf(Timestamp.class);
            assertThat(row.get("updated_at")).isNull();
            assertThat(rowCount()).isEqualTo(1);
        }

        @Test
        void originalFilenameLongerThan255IsTruncated() throws Exception {
            var bytes = pdfBytes("long-name");
            var longName = "a".repeat(296) + ".pdf";

            mockMvc.perform(multipart(URL).file(pdf(longName, bytes)))
                    .andExpect(status().isAccepted());

            assertThat((String) row(idOf(bytes)).get("original_filename")).hasSize(255);
        }

        @Test
        void differentContentWithTheSameFilenameCreatesTwoDocuments() throws Exception {
            var first = pdfBytes("first");
            var second = pdfBytes("second");

            mockMvc.perform(multipart(URL).file(pdf("same.pdf", first))).andExpect(status().isAccepted());
            mockMvc.perform(multipart(URL).file(pdf("same.pdf", second))).andExpect(status().isAccepted());

            assertThat(idOf(first)).isNotEqualTo(idOf(second));
            assertThat(rowCount()).isEqualTo(2);
            assertThat(filesOnDisk()).hasSize(2);
        }

        @Test
        void concurrentUploadsOfDifferentContentArePersistedIndependently() throws Exception {
            var uploads = 8;

            var statuses = uploadConcurrently(uploads, i -> pdfBytes("concurrent-" + i));

            assertThat(statuses).hasSize(uploads).containsOnly(202);
            assertThat(rowCount()).isEqualTo(uploads);
            assertThat(filesOnDisk()).hasSize(uploads);
            var ids = jdbc.queryForList("SELECT id FROM documents", UUID.class);
            assertThat(new HashSet<>(ids)).hasSize(uploads);
        }

        @Test
        void acceptedUploadIsWrittenToDisk() throws Exception {
            var bytes = pdfBytes("disk");

            mockMvc.perform(multipart(URL).file(pdf(bytes))).andExpect(status().isAccepted());

            var onDisk = storageDir.resolve(sha256(bytes) + ".pdf");
            assertThat(onDisk).hasBinaryContent(bytes);
            assertThat(filesOnDisk()).containsExactly(onDisk);
            // The name kept in the DB must be the name of the file actually written
            assertThat(row(idOf(bytes)).get("filename")).isEqualTo(onDisk.getFileName().toString());
        }

        @Test
        void fileJustBelowTheLimitIsAccepted() throws Exception {
            var bytes = pdfOfSize(MAX_UPLOAD_BYTES - ENVELOPE_HEADROOM);

            var response = postMultipart(bytes);

            assertThat(response.statusCode()).isEqualTo(202);
            assertThat(Files.size(storageDir.resolve(sha256(bytes) + ".pdf"))).isEqualTo(bytes.length);
        }

    }

    @Nested
    @DisplayName("400 Bad Request - " + URL)
    class BadRequest {

        @Test
        void missingFilePartReturns400() throws Exception {
            expectProblem(mockMvc.perform(multipart(URL)), 400);

            assertNothingPersisted();
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "null", "contentType", MediaType.APPLICATION_JSON_VALUE})
        void badContentTypeReturns400(String contentType) throws Exception {
            var invalid = new MockMultipartFile(
                    "file",
                    "invalid.pdf",
                    "null".equals(contentType) ? null : contentType,
                    pdfBytes("valid"));

            expectProblem(mockMvc.perform(multipart(URL).file(invalid)), 400);

            assertNothingPersisted();
        }

        @Test
        void missingFileHeaderReturns400() throws Exception {
            var fake = new MockMultipartFile(
                    "file",
                    "fake.pdf",
                    MediaType.APPLICATION_PDF_VALUE,
                    "plain text".getBytes(StandardCharsets.UTF_8));

            expectProblem(mockMvc.perform(multipart(URL).file(fake)), 400);

            assertNothingPersisted();
        }

    }

    @Nested
    @DisplayName("409 Conflict - " + URL)
    class Conflict {

        @Test
        void sameContentUploadedTwiceReturns409AndKeepsTheOriginal() throws Exception {
            var bytes = pdfBytes("duplicate");
            mockMvc.perform(multipart(URL).file(pdf("first.pdf", bytes))).andExpect(status().isAccepted());
            var originalId = idOf(bytes);

            expectProblem(mockMvc.perform(multipart(URL).file(pdf("first.pdf", bytes))), 409)
                    .andExpect(jsonPath("$.detail")
                            .value("Document already exists and is not processed."));

            assertThat(rowCount()).isEqualTo(1);
            assertThat(idOf(bytes)).isEqualTo(originalId);
            assertThat(filesOnDisk()).containsExactly(storageDir.resolve(sha256(bytes) + ".pdf"));
        }

        @Test
        void sameContentWithADifferentFilenameReturns409() throws Exception {
            var bytes = pdfBytes("duplicate-renamed");
            mockMvc.perform(multipart(URL).file(pdf("first.pdf", bytes))).andExpect(status().isAccepted());

            expectProblem(mockMvc.perform(multipart(URL).file(pdf("renamed.pdf", bytes))), 409);

            assertThat(rowCount()).isEqualTo(1);
            assertThat(filesOnDisk()).hasSize(1);
        }

        @Test
        void concurrentUploadsOfTheSameContentAcceptExactlyOne() throws Exception {
            var uploads = 6;
            var bytes = pdfBytes("race");

            var statuses = uploadConcurrently(uploads, _ -> bytes);

            assertThat(statuses).containsOnly(202, 409);
            assertThat(statuses.stream().filter(s -> s == 202).count()).isEqualTo(1);
            assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(uploads - 1);
            assertThat(rowCount()).isEqualTo(1);
            assertThat(filesOnDisk()).containsExactly(storageDir.resolve(sha256(bytes) + ".pdf"));
        }

    }

    @Nested
    @DisplayName("413 Payload Too Large - " + URL)
    class PayloadTooLarge {

        @Test
        void fileAboveTheLimitReturns413() throws Exception {
            // Slightly over the limit: Tomcat can swallow the remaining body and answer cleanly
            var response = postMultipart(pdfOfSize(MAX_UPLOAD_BYTES + ENVELOPE_HEADROOM));

            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
            assertThat(response.body()).contains("\"status\":413").contains("\"instance\":\"" + URL + "\"");
            assertNothingPersisted();
        }

    }

    @Nested
    @DisplayName("415 Unsupported Media Type - " + URL)
    class UnsupportedMediaType {

        @Test
        void emptyFileReturns400() throws Exception {
            var empty = new MockMultipartFile("file", "empty.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]);

            expectProblem(mockMvc.perform(multipart(URL).file(empty)), 400);

            assertNothingPersisted();
        }

        @Test
        void nonMultipartRequestReturns415() throws Exception {
            expectProblem(mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{}")), 415);

            assertNothingPersisted();
        }

    }

    @Nested
    @DisplayName("500 Internal Server Error - " + URL)
    class InternalServerError {

        @Test
        void storageFailureReturns500AndRollsBackTheRow() throws Exception {
            doThrow(new UncheckedIOException(new IOException("disk full"))).when(storage)
                    .save(any(), any());

            expectProblem(mockMvc.perform(multipart(URL).file(pdf(pdfBytes("storage-failure")))), 500)
                    // The internal cause must not leak to the client
                    .andExpect(jsonPath("$.detail").value("Unexpected error."));

            assertNothingPersisted();
        }

        @Test
        void partialFileIsRemovedWhenStorageFailsMidWrite() throws Exception {
            doAnswer(invocation -> {
                UUID id = invocation.getArgument(0);
                Files.write(storageDir.resolve(id + ".pdf"), new byte[]{1, 2, 3}); // simulates a partial write
                throw new UncheckedIOException(new IOException("disk full"));
            }).when(storage).save(any(), any());

            expectProblem(mockMvc.perform(multipart(URL).file(pdf(pdfBytes("partial")))), 500);

            assertNothingPersisted(); // no row and no leftover file
        }

        @Test
        void commitFailureRemovesTheFileAndTheRow() throws Exception {
            doAnswer(invocation -> {
                invocation.callRealMethod();
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new IllegalStateException("commit failed");
                    }
                });
                return null;
            }).when(repository).save(any(Document.class));

            expectProblem(mockMvc.perform(multipart(URL).file(pdf(pdfBytes("commit-failure")))), 500)
                    .andExpect(jsonPath("$.detail").value("Unexpected error."));

            assertNothingPersisted();
        }

    }

    @Test
    void migrationsCreateTheTableAndTheIndexes() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('documents')::text", String.class)).isEqualTo("documents");
        assertThat(indexDefinition("ix_documents_outbox_pending")).contains("WHERE").contains("STORED").contains("FAILURE");
        assertThat(indexDefinition("ux_documents_filename")).contains("UNIQUE");
    }

    // ---------------------------------------------------------------- helpers

    private static byte[] pdfBytes(String marker) {
        return ("%PDF-1.7\n% " + marker + "\n%%EOF").getBytes(StandardCharsets.US_ASCII);
    }

    // Unique content of an exact size, starting with the PDF signature
    private static byte[] pdfOfSize(int size) {
        var content = new byte[size];
        Arrays.fill(content, (byte) 'x');
        var header = ("%PDF-1.7\n% " + UUID.randomUUID() + "\n").getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, content, 0, header.length);
        return content;
    }

    private static MockMultipartFile pdf(byte[] bytes) {
        return pdf("sample.pdf", bytes);
    }

    private static MockMultipartFile pdf(String filename, byte[] bytes) {
        return new MockMultipartFile("file", filename, MediaType.APPLICATION_PDF_VALUE, bytes);
    }

    // Independent of the production hashing code on purpose
    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Path> filesOnDisk() throws IOException {
        try (var files = Files.list(storageDir)) {
            return files.toList();
        }
    }

    private UUID idOf(byte[] bytes) {
        return jdbc.queryForObject(
                "SELECT id FROM documents WHERE filename = ?",
                UUID.class,
                sha256(bytes) + ".pdf");
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap("SELECT * FROM documents WHERE id = ?", id);
    }

    private int rowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM documents", Integer.class);
    }

    private String indexDefinition(String name) {
        return jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE indexname = ?", String.class,
                name);
    }

    private void assertNothingPersisted() throws IOException {
        assertThat(rowCount()).isZero();
        assertThat(filesOnDisk()).isEmpty();
    }

    // Every error response must follow the Problem contract of the spec
    private static ResultActions expectProblem(ResultActions result, int status) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.instance").value(URL))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    // Fires all uploads at the same time and returns the HTTP statuses
    private List<Integer> uploadConcurrently(int uploads, IntFunction<byte[]> contentFor)
            throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(uploads)) {
            var futures = IntStream.range(0, uploads)
                    .mapToObj(i -> executor.submit(() -> {
                        start.await();
                        return mockMvc.perform(multipart(URL).file(pdf(contentFor.apply(i))))
                                .andReturn().getResponse().getStatus();
                    }))
                    .toList();
            start.countDown();

            var statuses = new ArrayList<Integer>();
            for (var future : futures) {
                statuses.add(future.get());
            }
            return statuses;
        }
    }

    // Plain HTTP call: MockMvc does not enforce the servlet container's multipart limits
    private HttpResponse<String> postMultipart(byte[] fileContent) throws Exception {
        var boundary = "it-" + UUID.randomUUID();
        var head = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"big.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        var tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + URL))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArrays(List.of(head, fileContent, tail)))
                .build();

        try (var client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

}
