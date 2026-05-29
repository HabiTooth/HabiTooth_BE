package com.habitooth.backend.domain.scan.storage;

import org.springframework.web.multipart.MultipartFile;

public interface ImageStorage {
    String store(MultipartFile file, String directory);
}
