package com.habitooth.backend.domain.scan.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface ImageStorage {

    /** 저장 파일명을 UUID 로만 만든다. 식별용 접두사가 필요하면 3-인자 버전을 쓸 것. */
    default String store(MultipartFile file, String directory) {
        return store(file, directory, null);
    }

    /**
     * @param filenamePrefix 저장 파일명 앞에 붙일 식별자(예: {@code "LOWER_FRONT_UV"}).
     *                       null/빈 값이면 UUID 만 쓴다. 파일명 유일성은 여전히 UUID 가 보장한다.
     */
    String store(MultipartFile file, String directory, String filenamePrefix);

    Resource loadAsResource(String imageUrl);

    String getFilename(String imageUrl);
}
