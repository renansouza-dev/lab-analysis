package com.renansouza.api.pdfservice.documents.service;

import com.renansouza.api.pdfservice.documents.exceptions.DocumentNotAllowedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class Sha256Service {

    public String hash(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }

            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new DocumentNotAllowedException("Could not calculate document hash", e);
        }
    }

}
