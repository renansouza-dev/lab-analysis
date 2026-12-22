package com.renansouza.api.pdfservice.documents.service;

import org.springframework.web.multipart.MultipartFile;

public interface DocumentsService {

    void storeDocument(MultipartFile file);

}
