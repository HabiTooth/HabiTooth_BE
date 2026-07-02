package com.habitooth.backend.domain.ai.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import java.util.List;

@Getter
@AllArgsConstructor
@Schema(description = "세션 단위 AI 분석 최종 응답 DTO")
public class SessionAnalyzeResponse {

    @Schema(description = "촬영 세션 ID", example = "12")
    private Long sessionId;

    @Schema(description = "세션 내 각 이미지별 AI 분석 결과 목록")
    private List<AiAnalyzeResponse> analysisResults;
}