package com.habitooth.backend.domain.common.type;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "촬영 구역 타입")
public enum ViewType {

    // 설측 6구역: 상악/하악 각 좌/중/우
    UPPER_LEFT,   // 상악 좌
    UPPER_CENTER, // 상악 중앙
    UPPER_RIGHT,  // 상악 우
    LOWER_LEFT,   // 하악 좌
    LOWER_CENTER, // 하악 중앙
    LOWER_RIGHT,  // 하악 우

    // 외측 3구역: 좌/중/우
    OUTER_LEFT,    // 외측 좌
    OUTER_CENTER,  // 외측 중앙
    OUTER_RIGHT,   // 외측 우
}
