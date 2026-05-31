package com.habitooth.backend.domain.scan.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface ImageStorage {
    String store(MultipartFile file, String directory);

    Resource loadAsResource(String imageUrl);

    String getFilename(String imageUrl);
}
