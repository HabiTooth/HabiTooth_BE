package com.habitooth.backend.domain.report.converter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.report.dto.response.ReportDetectedIssueResponse;
import com.habitooth.backend.domain.report.dto.response.ReportPolygonPoint;
import com.habitooth.backend.domain.report.dto.response.ReportToothAreaResponse;
import com.habitooth.backend.domain.report.dto.response.SingleImageReportResponse;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class ReportConverter {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static SingleImageReportResponse toSingleImageReportResponse(
            AnalysisResult analysisResult
    ) {
        return SingleImageReportResponse.builder()
                .analysisResultId(analysisResult.getId())
                .scanImageId(getScanImageId(analysisResult))
                .taskId(analysisResult.getAiTaskId())
                .analysisStatus(analysisResult.getAnalysisStatus())
                .viewType(analysisResult.getViewType())
                .totalScore(analysisResult.getTotalScore())
                .recommendation(analysisResult.getRecommendation())
                .teeth(toToothAreaResponses(analysisResult.getToothAreas()))
                .issues(toDetectedIssueResponses(analysisResult.getDetectedIssues()))
                .createdAt(analysisResult.getCreatedAt())
                .build();
    }

    private static Long getScanImageId(AnalysisResult analysisResult) {
        return analysisResult.getScanImage().getId();
    }

    private static List<ReportToothAreaResponse> toToothAreaResponses(
            List<AnalysisToothArea> toothAreas
    ) {
        return toothAreas.stream()
                .map(ReportConverter::toToothAreaResponse)
                .toList();
    }

    private static ReportToothAreaResponse toToothAreaResponse(
            AnalysisToothArea toothArea
    ) {
        return ReportToothAreaResponse.builder()
                .areaId(toothArea.getAreaId())
                .toothNumber(toothArea.getToothNumber())
                .templateRegionId(toothArea.getTemplateRegionId())
                .polygon(toPolygonPoints(toothArea.getPolygonJson()))
                .build();
    }

    private static List<ReportDetectedIssueResponse> toDetectedIssueResponses(
            List<AnalysisDetectedIssue> detectedIssues
    ) {
        return detectedIssues.stream()
                .map(ReportConverter::toDetectedIssueResponse)
                .toList();
    }

    private static ReportDetectedIssueResponse toDetectedIssueResponse(
            AnalysisDetectedIssue detectedIssue
    ) {
        return ReportDetectedIssueResponse.builder()
                .toothNumber(detectedIssue.getToothNumber())
                .templateRegionId(detectedIssue.getTemplateRegionId())
                .lesionType(detectedIssue.getLesionType())
                .confidence(detectedIssue.getConfidence())
                .riskLevel(detectedIssue.getRiskLevel())
                .polygon(toPolygonPoints(detectedIssue.getPolygonJson()))
                .build();
    }

    private static List<ReportPolygonPoint> toPolygonPoints(String polygonJson) {
        try {
            return objectMapper.readValue(
                    polygonJson,
                    new TypeReference<List<ReportPolygonPoint>>() {}
            );
        } catch (JsonProcessingException e) {
            log.error("polygonJson 파싱 실패. polygonJson={}", polygonJson, e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }
}