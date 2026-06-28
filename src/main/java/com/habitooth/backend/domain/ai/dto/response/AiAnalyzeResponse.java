package com.habitooth.backend.domain.ai.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.habitooth.backend.domain.common.type.ViewType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
@Schema(description = "AI 분석 응답 DTO")
public class AiAnalyzeResponse {

    @Schema(description = "분석한 촬영 이미지 ID", example = "1")
    private Long scanImageId;

    @Schema(description = "FastAPI 분석 task ID", example = "b6f4d2e2-8e71-4f9c-9f76-0c67e68a1b91")
    private String taskId;

    @Schema(description = "촬영 구역 타입", example = "UPPER_CENTER")
    private ViewType viewType;

    @Schema(description = "분석 상태", example = "COMPLETED")
    private String status;

    @Schema(description = "치아 영역 세그멘테이션 결과 목록")
    private List<ToothAreaResult> teeth;

    @Schema(description = "치석 또는 치태 탐지 결과 목록")
    @JsonProperty("detectedIssues")
    private List<DetectedIssueResult> issues;

    @Schema(description = "임시 구강 건강 점수", example = "82")
    private Integer totalScore;

    @Schema(description = "분석 기반 추천 문구", example = "치석 의심 부위가 일부 발견되었습니다. 구강 관리를 권장합니다.")
    private String recommendation;
}