package com.renansouza.api.pdfservice.documents.web;

import com.renansouza.api.pdfservice.documents.service.DocumentsService;
import com.renansouza.lab_analysis.api.DocumentsApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RequestMapping("/v1")
@RestController
public class DocumentsController implements DocumentsApi {

    private final DocumentsService service;

    public DocumentsController(DocumentsService service) {
        this.service = service;
    }

    @Override
    public ResponseEntity<Void> uploadDocument(MultipartFile file) {
        service.storeDocument(file);
        return ResponseEntity.accepted().build();
    }

}
