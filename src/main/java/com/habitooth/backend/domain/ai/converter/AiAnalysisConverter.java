package com.habitooth.backend.domain.ai.converter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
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

    private static final double DAMAGE_K = 3.0;

    private static final int MIN_VALID_TEETH = 3;

    /**
     * 점수 산식 버전. FastAPI 가 주는 값이 아니라 Spring 점수 스키마 버전이다.
     * AiAnalysisService.SCORE_VERSION 과 반드시 같은 값을 유지할 것.
     */
    private static final String SCORE_VERSION = "v2.1";

    public static AnalysisResult toAnalysisResult(
            ScanImage scanImage,
            AiAnalyzeResponse response
    ) {
        // FastAPI 는 구역 점수를 주지 않으므로 치아별 toothScore 로부터 합성한다.
        // (AiAnalysisService.computeZoneScore 와 동일 산식)
        Double zoneScore = computeZoneScore(response.getToothStatuses());
        boolean zoneValid = zoneScore != null;
 
        AnalysisResult analysisResult = AnalysisResult.builder()
                .scanImage(scanImage)
                .analysisStatus(AnalysisStatus.SUCCESS)
                .viewType(response.getViewType())
                .aiTaskId(response.getTaskId())
                .zoneScore(zoneScore)
                .zoneValid(zoneValid)
                .detectedToothCount(response.getDetectedToothCount())
                .scoreVersion(SCORE_VERSION)
                .totalCalculusRatio(response.getTotalCalculusRatio())
                .totalPlaqueRatio(response.getTotalPlaqueRatio())
                .recommendation(response.getRecommendation())
                .build();
 
        // 🆕 teeth(원본 폴리곤) 가 아니라 toothStatuses(위험도 포함) 기준으로 저장.
        if (response.getToothStatuses() != null) {
            response.getToothStatuses().stream()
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

    private static AnalysisToothArea toAnalysisToothArea(ToothStatusResult  result) {
        return AnalysisToothArea.builder()
                .toothNumber(result.getToothNumber())
                .templateRegionId(result.getTemplateRegionId())
                .lesionType(result.getLesionType())
                .areaRatio(result.getAreaRatio())
                .toothScore(computeToothScore(result.getAreaRatio()))
                .riskLevel(result.getRiskLevel())
                .build();
    }

    private static Double computeToothScore(Double areaRatio) {
        if (areaRatio == null) {
            return 100.0;
        }
        return Math.max(0.0, 100.0 - DAMAGE_K * areaRatio);
    }

    private static Double computeZoneScore(List<ToothStatusResult> toothStatuses) {
        if (toothStatuses == null || toothStatuses.size() < MIN_VALID_TEETH) {
            return null;
        }
        double[] scores = toothStatuses.stream()
                .mapToDouble(t -> computeToothScore(t.getAreaRatio()))
                .toArray();
        double avg = java.util.Arrays.stream(scores).average().orElse(0.0);
        double min = java.util.Arrays.stream(scores).min().orElse(0.0);
        return Math.round((0.7 * avg + 0.3 * min) * 10) / 10.0;
    }

     private static AnalysisDetectedIssue toAnalysisDetectedIssue(DetectedIssueResult result) {
        return AnalysisDetectedIssue.builder()
                .toothNumber(result.getToothNumber())
                .templateRegionId(result.getTemplateRegionId())
                .lesionType(result.getLesionType())
                .confidence(result.getConfidence())
                // riskLevel 은 치아 단위(toothStatuses)로 이관되어 여기서는 채우지 않는다.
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