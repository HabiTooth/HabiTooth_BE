package com.habitooth.backend.domain.llm.dto;

import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class LlmIssueInput {

    private Integer toothNumber;
    private LesionType lesionType;
    private Double confidence;
    private RiskLevel riskLevel;
}
