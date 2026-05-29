package com.habitooth.backend.domain.scan.storage;

import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Slf4j
@Component
public class LocalImageStorage implements ImageStorage {

    private static final String UPLOAD_ROOT = "uploads";

    @Override
    public String store(MultipartFile file, String directory) {
        validateFile(file);

        try {
            Path uploadPath = Path.of(System.getProperty("user.dir"), UPLOAD_ROOT, directory)
                    .toAbsolutePath()
                    .normalize();

            Files.createDirectories(uploadPath);

            String originalFilename = file.getOriginalFilename();
            String extension = extractExtension(originalFilename);
            String storedFilename = UUID.randomUUID() + extension;

            Path targetPath = uploadPath.resolve(storedFilename)
                    .toAbsolutePath()
                    .normalize();

            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, targetPath);
            }

            return "/" + UPLOAD_ROOT + "/" + directory + "/" + storedFilename;

        } catch (IOException e) {
            log.error("이미지 저장 실패", e);
            throw new ScanHandler(ErrorCode.IMAGE_UPLOAD_FAILED);
        }
    }


    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ScanHandler(ErrorCode.EMPTY_IMAGE_FILE);
        }

        String contentType = file.getContentType();

        if (contentType == null || !contentType.startsWith("image/")) {
            throw new ScanHandler(ErrorCode.INVALID_IMAGE_FILE);
        }
    }

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }

        return filename.substring(filename.lastIndexOf("."));
    }
}