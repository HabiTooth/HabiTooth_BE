package com.habitooth.backend.domain.dashboard.dto.response;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class DashboardScoreResponse {
    private Long sessionId;
    private Integer score;
    private Integer scoreDiff;   // 이전 세션 대비 점수 차이 (null = 이전 세션 없음)
    private LocalDateTime scannedAt;
}
