package com.habitooth.backend.domain.ai.dto.fastapi;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiToothStatus {
    private Integer toothNumber;
    private String lesionType;
    private Double areaRatio;
    /** FastAPI 가 계산한 치아 점수(0~100). Spring 은 재계산하지 않고 그대로 저장한다. */
    private Double toothScore;
    private String riskLevel;
}
