package com.habitooth.backend.domain.llm.dto.eeve;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class EeveIssue {

    private Integer toothNumber;
    private String lesionType;
    private Double confidence;
    private String riskLevel;
}
