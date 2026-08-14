package com.habitooth.backend.domain.ai.dto.fastapi;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiTaskResultResponse {
    private Boolean isSuccess;
    private String message;
    private FastApiTaskResult result;
}