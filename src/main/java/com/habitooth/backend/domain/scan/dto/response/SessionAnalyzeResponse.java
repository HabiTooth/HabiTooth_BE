package com.habitooth.backend.domain.scan.dto.response;

import com.habitooth.backend.domain.scan.dto.AnalysisResultSummary;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class SessionAnalyzeResponse {
    private Long sessionId;
    private List<AnalysisResultSummary> analysisResultSummaries;
    private Integer averageScore;
}
