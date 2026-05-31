package com.habitooth.backend.domain.ai.type;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "촬영 광원 타입")
public enum LightType {
    WHITE_LED,
    UV
}
