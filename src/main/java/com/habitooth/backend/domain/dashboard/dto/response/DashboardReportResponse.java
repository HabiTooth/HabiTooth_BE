package com.habitooth.backend.domain.dashboard.dto.response;

import com.habitooth.backend.domain.common.type.RiskLevel;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class DashboardReportResponse {
    private Long sessionId;
    private LocalDateTime scannedAt;
    private int averageScore;
    private RiskLevel plaqueRiskLevel;
    private RiskLevel calculusRiskLevel;
}
