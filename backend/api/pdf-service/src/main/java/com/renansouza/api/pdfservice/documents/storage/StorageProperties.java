package com.renansouza.api.pdfservice.documents.storage;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;

@ConfigurationProperties("app.storage")
@Validated
public record StorageProperties(@NotNull Path directory) {

}