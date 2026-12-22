Feature: Document upload

  As an API consumer
  I want to upload PDF documents
  So that they can be stored by the system

  Background:
    Given the document API is available

  @smoke
  Scenario: Successfully upload a valid PDF
    Given I have a valid PDF document
    When I upload the document
    Then the response status should be 202

  @validation
  Scenario: Reject an invalid PDF
    Given I have an invalid PDF document
    When I upload the document
    Then the response status should be 400

  @validation
  Scenario: Reject a duplicate document
    Given I have a valid PDF document
    When I upload the same document twice
    Then the response status should be 409

  @validation
  Scenario: Reject a document exceeding the maximum size
    Given I have a PDF document exceeding 10 MB
    When I upload the document
    Then the response status should be 413

  @validation
  Scenario: Reject a document with a non-PDF content type
    Given I have a document with a non-PDF content type
    When I upload the document
    Then the response status should be 400

  @validation
  Scenario: Reject a request that is not multipart
    When I send a JSON body instead of a file
    Then the response status should be 415

  @validation
  Scenario: Reject a request without the file part
    When I send a multipart request without the file part
    Then the response status should be 400

  @validation
  Scenario: Reject an empty file
    Given I have an empty PDF document
    When I upload the document
    Then the response status should be 400

  @validation
  Scenario: Reject a file without the .pdf extension
    Given I have a valid PDF document named "document.txt"
    When I upload the document
    Then the response status should be 400

  @validation
  Scenario Outline: Reject content without a proper PDF header
    Given I have a document with the content "<content>"
    When I upload the document
    Then the response status should be 400

    Examples:
      | content     |
      | %PDF-1      |
      | %PDF-1,7    |
      | %PDF-a.7    |
      | hello world |

  @validation
  Scenario: Reject the same content under a different file name
    Given I have a valid PDF document
    When I upload the document and then upload it again as "renamed.pdf"
    Then the response status should be 409

  @boundary
  Scenario: Accept a file at the documented maximum size
    Given I have a PDF document of 10000000 bytes
    When I upload the document
    Then the response status should be 202
    And the response body should be empty