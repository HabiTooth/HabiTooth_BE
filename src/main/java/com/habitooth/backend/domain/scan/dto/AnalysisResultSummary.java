package com.habitooth.backend.domain.scan.dto;

import com.habitooth.backend.domain.common.type.ViewType;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class AnalysisResultSummary {
    Long analysisResultId;
    Integer score;
    ViewType viewType;
}