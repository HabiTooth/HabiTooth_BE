package com.habitooth.backend.domain.ai.dto.fastapi;


import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiResultData {
    private List<FastApiToothArea> toothArea;
    private List<FastApiDetectedIssue> detectedIssues;
    private Integer totalScore;
    private String recommendation;
}