package com.habitooth.backend.domain.ai.converter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.dto.response.ToothAreaResult;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.List;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class AiAnalysisConverter {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static AnalysisResult toAnalysisResult(
            ScanImage scanImage,
            AiAnalyzeResponse response
    ) {
        AnalysisResult analysisResult = AnalysisResult.builder()
                .scanImage(scanImage)
                .analysisStatus(AnalysisStatus.SUCCESS)
                .viewType(response.getViewType())
                .aiTaskId(response.getTaskId())
                .totalScore(response.getTotalScore())
                .recommendation(response.getRecommendation())
                .build();

        if (response.getTeeth() != null) {
            response.getTeeth().stream()
                    .map(AiAnalysisConverter::toAnalysisToothArea)
                    .forEach(analysisResult::addToothArea);
        }

        if (response.getIssues() != null) {
            response.getIssues().stream()
                    .map(AiAnalysisConverter::toAnalysisDetectedIssue)
                    .forEach(analysisResult::addDetectedIssue);
        }

        return analysisResult;
    }

    private static AnalysisToothArea toAnalysisToothArea(ToothAreaResult result) {
        return AnalysisToothArea.builder()
                .areaId(result.getAreaId())
                .toothNumber(result.getToothNumber())
                .templateRegionId(result.getTemplateRegionId())
                .polygonJson(toPolygonJson(result.getPolygon()))
                .build();
    }

    private static AnalysisDetectedIssue toAnalysisDetectedIssue(DetectedIssueResult result) {
        return AnalysisDetectedIssue.builder()
                .toothNumber(result.getToothNumber())
                .templateRegionId(result.getTemplateRegionId())
                .lesionType(result.getLesionType())
                .confidence(result.getConfidence())
                .riskLevel(result.getRiskLevel())
                .polygonJson(toPolygonJson(result.getPolygon()))
                .build();
    }

    private static String toPolygonJson(List<PolygonPoint> polygon) {
        try {
            return objectMapper.writeValueAsString(polygon);
        } catch (JsonProcessingException e) {
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }
}