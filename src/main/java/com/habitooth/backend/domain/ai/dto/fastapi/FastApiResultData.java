package com.habitooth.backend.domain.ai.dto.fastapi;


import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiResultData {
    private Integer sessionId;
    private Integer totalScore;
    private FastApiSummary summary;
    private List<FastApiToothStatus> toothStatuses;
}