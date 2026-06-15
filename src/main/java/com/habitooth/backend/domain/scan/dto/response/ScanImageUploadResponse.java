package com.habitooth.backend.domain.scan.dto.response;

import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ScanImageUploadResponse {
    private Long sessionId;
    private Long imageId;
    private LightType lightType;
    private ViewType viewType;
    private String imageUrl;
}
