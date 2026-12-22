package com.renansouza.api.pdfservice.documents.storage;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentStorageException;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Component
class FileSystemDocumentFileStorage implements DocumentFileStorage {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileSystemDocumentFileStorage.class);
    private final ObservationRegistry observationRegistry;
    private final Path root;

    FileSystemDocumentFileStorage(StorageProperties props, ObservationRegistry observationRegistry) {
        this.root = props.directory().toAbsolutePath().normalize();
        this.observationRegistry = observationRegistry;
        try {
            Files.createDirectories(root);
            LOGGER.info("Document storage initialised at {}", root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create storage directory: " + root, e);
        }
    }

    @Override
    public void save(String filename, MultipartFile file) {
        Path destination = root.resolve(filename);
        Path temporary = root.resolve(filename + "." + UUID.randomUUID() + ".tmp");

        try {
            observation("document.storage.save")
                    .highCardinalityKeyValue("file.name", filename)
                    .highCardinalityKeyValue("file.size", String.valueOf(file.getSize()))
                    .observeChecked(() -> {
                        observation("document.storage.write-temp")
                                .observeChecked(() -> copyToTemporary(file, temporary));
                        LOGGER.debug("File saved on temporary folder at {} with filename {}", temporary, filename);

                        observation("document.storage.move")
                                .observeChecked(() -> Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE));
                        LOGGER.debug("File moved to permanent folder at {}", destination);
                    });
        } catch (IOException e) {
            throw new DocumentStorageException("Failed to store file " + filename, e);
        } finally {
            try {
                Files.deleteIfExists(temporary);
                LOGGER.debug("Temporary file {} deleted successfully", filename);
            } catch (IOException e) {
                LOGGER.warn("Could not delete temporary file {}", temporary, e);
            }
        }
    }

    @Override
    public void delete(String filename) {
        try {
            observation("document.storage.delete")
                    .highCardinalityKeyValue("file.name", filename)
                    .observeChecked(() -> {
                        Files.deleteIfExists(root.resolve(filename));
                        LOGGER.warn("Transaction rolled back, removing stored file filename={}", filename);
                    });
        } catch (IOException e) {
            throw new DocumentStorageException("Failed to delete file " + filename, e);
        }
    }

    @Override
    public void deleteQuietly(String filename) {
        try {
            delete(filename);
        } catch (DocumentStorageException e) {
            LOGGER.warn("Could not delete file {}", filename, e);
        }
    }

    private Observation observation(String name) {
        return Observation.createNotStarted(name, observationRegistry)
                .lowCardinalityKeyValue("storage.type", "filesystem");
    }

    private static void copyToTemporary(MultipartFile file, Path temporary) throws IOException {
        try (InputStream input = file.getInputStream()) {
            Files.copy(input, temporary);
        }
    }

}
