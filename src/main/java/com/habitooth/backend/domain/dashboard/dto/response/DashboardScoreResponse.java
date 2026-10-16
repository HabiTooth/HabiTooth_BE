package com.habitooth.backend.domain.dashboard.dto.response;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class DashboardScoreResponse {
    private Long sessionId;
    private Double score;        // 세션 종합 점수(소수 1자리). 유효 구역이 없으면 0.0
    private Double scoreDiff;    // 이전 세션 대비 점수 차이, 소수 1자리 (null = 이전 세션 없음)
    private LocalDateTime scannedAt;
}
