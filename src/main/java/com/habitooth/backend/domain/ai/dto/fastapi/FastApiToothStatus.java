package com.habitooth.backend.domain.ai.dto.fastapi;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiToothStatus {
    private Integer toothNumber;
    private String lesionType;
    private Double areaRatio;
    private String riskLevel;
}