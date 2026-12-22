package com.renansouza.api.pdfservice.documents.storage;

import org.springframework.web.multipart.MultipartFile;

public interface DocumentFileStorage {

    void save(String filename, MultipartFile file);

    void delete(String filename);

    void deleteQuietly(String filename);

}
