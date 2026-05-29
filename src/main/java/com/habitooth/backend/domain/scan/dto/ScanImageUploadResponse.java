package com.habitooth.backend.domain.scan.dto;

import com.habitooth.backend.domain.scan.entity.ScanImageType;
import com.habitooth.backend.domain.scan.entity.ScanRegion;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ScanImageUploadResponse {
    private Long sessionId;
    private Long imageId;
    private ScanImageType imageType;
    private ScanRegion region;
    private String imageUrl;
}
