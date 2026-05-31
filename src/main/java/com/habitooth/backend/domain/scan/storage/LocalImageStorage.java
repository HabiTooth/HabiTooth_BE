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
    public String store(MultipartFile file, String directory) {
        validateFile(file);

        try {
            Path uploadPath = Path.of(System.getProperty("user.dir"), uploadDir, directory)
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

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }

        return filename.substring(filename.lastIndexOf("."));
    }
}