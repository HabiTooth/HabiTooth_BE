package com.habitooth.backend.domain.ai.dto.fastapi;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiSummary {
    private Double totalPlaqueRatio;
    private Double totalCalculusRatio;
}