package com.renansouza.api.pdfservice;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import net.serenitybdd.rest.SerenityRest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Step definitions for the document upload feature.
 * <p>
 * Every scenario uploads a PDF with unique bytes, because the service rejects documents whose
 * SHA-256 is already stored. This keeps scenarios independent of each other, of the database
 * state left by previous runs, and safe to run in parallel.
 */
public class DocumentSteps {

    private static final String DOCUMENTS_ENDPOINT = "/v1/documents";
    private static final String VALID_PDF_RESOURCE = "/files/valid.pdf";
    private static final int OVERSIZED_BYTES = 11 * 1024 * 1024; // service limit is 10 MB

    private String baseUrl;
    private byte[] content;
    private String fileName = "document.pdf";
    private String contentType = "application/pdf";
    private Response response;

    @Given("the document API is available")
    public void documentApiIsAvailable() {
        baseUrl = System.getProperty("api.base.url", "http://localhost:8080");
        int status = SerenityRest.given().baseUri(baseUrl).get("/actuator/health").statusCode();
        assertThat("health of " + baseUrl, status, equalTo(200));
    }

    @Given("I have a valid PDF document")
    public void iHaveAValidPdfDocument() {
        content = uniqueValidPdf();
    }

    @Given("I have an invalid PDF document")
    public void iHaveAnInvalidPdfDocument() {
        // Right extension and content type, but the bytes do not carry the PDF signature
        content = "this is not a pdf".getBytes(StandardCharsets.UTF_8);
    }

    @Given("I have a PDF document exceeding 10 MB")
    public void iHaveAnOversizedPdfDocument() {
        // Valid header followed by padding; only the size matters for this scenario
        byte[] header = uniqueValidPdf();
        content = Arrays.copyOf(header, OVERSIZED_BYTES);
    }

    @Given("I have a document with a non-PDF content type")
    public void iHaveAnUnsupportedMediaType() {
        content = uniqueValidPdf();
        contentType = "application/octet-stream";
    }

    @Given("I have an empty PDF document")
    public void iHaveAnEmptyPdfDocument() {
        content = new byte[0];
    }

    @Given("I have a valid PDF document named {string}")
    public void iHaveAValidPdfDocumentNamed(String name) {
        content = uniqueValidPdf();
        fileName = name;
    }

    @Given("I have a document with the content {string}")
    public void iHaveADocumentWithTheContent(String text) {
        content = text.getBytes(StandardCharsets.UTF_8);
    }

    @Given("I have a PDF document of {int} bytes")
    public void iHaveAPdfDocumentOfBytes(int size) {
        // Pads the unique sample with zeros up to the requested size
        content = Arrays.copyOf(uniqueValidPdf(), size);
    }

    @When("I upload the document")
    public void iUploadTheDocument() {
        response = upload();
    }

    @When("I upload the same document twice")
    public void iUploadTheSameDocumentTwice() {
        assertThat("first upload must be accepted", upload().statusCode(), equalTo(202));
        response = upload();
    }

    @When("I send a JSON body instead of a file")
    public void iSendAJsonBodyInsteadOfAFile() {
        response = SerenityRest.given()
                .baseUri(baseUrl)
                .contentType("application/json")
                .body("{}")
                .when()
                .post(DOCUMENTS_ENDPOINT);
    }

    @When("I send a multipart request without the file part")
    public void iSendAMultipartRequestWithoutTheFilePart() {
        response = SerenityRest.given()
                .baseUri(baseUrl)
                .multiPart("unexpected", "value")
                .when()
                .post(DOCUMENTS_ENDPOINT);
    }

    @When("I upload the document and then upload it again as {string}")
    public void iUploadTheDocumentAndThenAgainAs(String newName) {
        assertThat("first upload must be accepted", upload().statusCode(), equalTo(202));
        fileName = newName;
        response = upload();
    }


    @Then("the response status should be {int}")
    public void responseStatusShouldBe(int expectedStatus) {
        assertThat(response.statusCode(), equalTo(expectedStatus));
    }

    @Then("the response body should be empty")
    public void theResponseBodyShouldBeEmpty() {
        assertThat(response.asByteArray().length, equalTo(0));
    }

    private Response upload() {
        return SerenityRest.given()
                .baseUri(baseUrl)
                .multiPart("file", fileName, content, contentType)
                .when()
                .post(DOCUMENTS_ENDPOINT);
    }

    /**
     * Returns the sample PDF with a unique comment appended after the end-of-file marker, which
     * changes the SHA-256 without affecting the PDF signature the service validates.
     */
    private byte[] uniqueValidPdf() {
        try (var input = getClass().getResourceAsStream(VALID_PDF_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Test resource not found: " + VALID_PDF_RESOURCE);
            }
            byte[] original = input.readAllBytes();
            byte[] suffix = ("\n%unique-" + UUID.randomUUID() + "\n").getBytes(StandardCharsets.US_ASCII);
            byte[] unique = Arrays.copyOf(original, original.length + suffix.length);
            System.arraycopy(suffix, 0, unique, original.length, suffix.length);
            return unique;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}