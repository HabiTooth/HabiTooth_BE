package com.habitooth.backend.domain.ai.type;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "촬영 구역 타입")
public enum ViewType {
    UPPER_FRONT,
    LOWER_FRONT,
    UPPER_LEFT,
    UPPER_RIGHT,
    LOWER_LEFT,
    LOWER_RIGHT,
    FULL_ARCH
}
