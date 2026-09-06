package com.habitooth.backend.domain.scan.storage;

import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class LocalImageStorage implements ImageStorage {

    @Value("${file.upload-dir}")
    private String uploadDir;


    @Override
    public String store(MultipartFile file, String directory, String filenamePrefix) {
        validateFile(file);

        try {
            Path uploadPath = Path.of(System.getProperty("user.dir"), uploadDir, directory)
                    .toAbsolutePath()
                    .normalize();

            Files.createDirectories(uploadPath);

            String originalFilename = file.getOriginalFilename();
            String extension = extractExtension(originalFilename);
            // 접두사는 사람이 읽기 위한 것이고, 유일성은 UUID 가 책임진다.
            // (같은 구역·광원을 재업로드해도 파일이 덮어써지지 않는다)
            String storedFilename = sanitizePrefix(filenamePrefix) + UUID.randomUUID() + extension;

            Path targetPath = uploadPath.resolve(storedFilename)
                    .toAbsolutePath()
                    .normalize();

            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, targetPath);
            }

            return "/" + uploadDir + "/" + directory + "/" + storedFilename;

        } catch (IOException e) {
            log.error("이미지 저장 실패", e);
            throw new ScanHandler(ErrorCode.IMAGE_UPLOAD_FAILED);
        }
    }


    @Override
    public Resource loadAsResource(String imageUrl) {
        try {
            String relativePath = normalizeImageUrl(imageUrl);
            Path filePath = Paths.get(uploadDir).resolve(relativePath).normalize();

            Resource resource = new UrlResource(filePath.toUri());

            if (!resource.exists()) {
                throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_FOUND);
            }

            if(!resource.isReadable()){
                throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_READABLE);
            }

            return resource;

        } catch (AiAnalysisHandler e) {
            throw e;
        }catch (MalformedURLException e) {
            log.error("이미지 로드 실패", e);
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_URL_INVALID);
        }
    }

    @Override
    public String getFilename(String imageUrl) {
        String relativePath = normalizeImageUrl(imageUrl);
        return Paths.get(relativePath).getFileName().toString();
    }

    private String normalizeImageUrl(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank()) {
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_URL_EMPTY);
        }

        String normalizedUrl = imageUrl.trim();

        if (imageUrl.startsWith("/uploads/")) {
            return normalizedUrl.replaceFirst("/uploads/", "");
        }

        if (imageUrl.startsWith("uploads/")) {
            return normalizedUrl.replaceFirst("uploads/", "");
        }

        if (imageUrl.startsWith("/")) {
            return normalizedUrl.substring(1);
        }

        return normalizedUrl;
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

    /**
     * 파일명에 들어가도 안전한 문자만 남기고 뒤에 구분자 {@code _} 를 붙인다.
     * 경로 조작({@code ../})이나 OS 별 금칙문자가 접두사를 통해 들어오지 못하게 막는다.
     */
    private String sanitizePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "";
        }

        String sanitized = prefix.trim().replaceAll("[^A-Za-z0-9_-]", "");
        return sanitized.isEmpty() ? "" : sanitized + "_";
    }

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }

        return filename.substring(filename.lastIndexOf("."));
    }
}