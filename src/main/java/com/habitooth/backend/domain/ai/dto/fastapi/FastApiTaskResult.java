package com.habitooth.backend.domain.ai.dto.fastapi;

import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiTaskResult {
    private List<FastApiToothArea> toothArea;
    private List<FastApiDetectedIssue> detectedIssues;

    private List<FastApiToothStatus> toothStatuses;

    private Double totalCalculusRatio;
    private Double totalPlaqueRatio;
    private Integer totalScore;
}
