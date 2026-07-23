package com.habitooth.backend.domain.llm.dto;

import com.habitooth.backend.domain.common.type.RiskLevel;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class LlmReportResult {

    private List<RiskDetailItem> riskDetail;
    private List<ManagementItem> management;
    private String disclaimer;

    @Getter
    @Builder
    public static class RiskDetailItem {
        private String title;
        private String detail;
        private RiskLevel riskLevel;
    }

    @Getter
    @Builder
    public static class ManagementItem {
        private String title;
        private String detail;
    }
}
