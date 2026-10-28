package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.fastapi.FastApiCalculusCrossCheck;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiDetectedIssue;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiFluorescenceToothStatus;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiOverlay;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPlaqueFluorescenceResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPlaqueRegion;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPoint;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiResultData;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResult;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResultResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiToothArea;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiToothStatus;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CalculusCrossCheckResult;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.OverlayImageResult;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.dto.response.ToothAreaResult;
import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.ai.service.ScoreCalculator;
import com.habitooth.backend.domain.ai.type.ToothDetectionStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;

/**
 * FastAPI 응답(report/generate + task result + plaque-fluorescence) → Spring 내부 {@link AiAnalyzeResponse} 변환.
 *
 * <p>{@link FastApiAiAnalysisClient}(실제 HTTP 호출)와 {@link DemoFixtureAiAnalysisClient}(시연용 고정 응답)가
 * 같은 변환 규칙을 공유하도록 분리했다. 상태를 갖지 않는다.
 */
@Slf4j
public class FastApiResponseConverter {

    public AiAnalyzeResponse convertToAnalyzeResponse(
            Long scanImageId,
            String taskId,
            ViewType requestViewType,
            LightType lightType,
            FastApiTaskResultResponse taskResultResponse,
            FastApiReportResponse reportResponse,
            CalculusCrossCheckResult calculusCrossCheck
    ) {
        FastApiTaskResult taskResult = taskResultResponse.getResult();
        FastApiResultData reportResult = reportResponse.getResult();

        if (taskResult.getToothArea() == null || taskResult.getToothArea().isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.AI_TOOTH_AREA_EMPTY);
        }


        List<ToothAreaResult> teeth = taskResult.getToothArea().stream()
                .map(this::convertToothArea)
                .toList();

        // analyze() 에서 광원별로 한쪽 파이프라인만 태우므로, 결과를 읽는 쪽도 같은
        // 기준으로 갈라야 한다. UV 이미지의 치아 상태/병변 위치는 모델 기반
        // toothStatuses·detectedIssues 가 아니라 fluorescenceToothStatuses 에 들어있다.
        boolean fluorescenceMode = lightType == LightType.UV_LIGHT;

        List<FastApiFluorescenceToothStatus> fluorescenceStatuses =
                !fluorescenceMode || reportResult.getFluorescenceToothStatuses() == null
                        ? List.of()
                        : reportResult.getFluorescenceToothStatuses();

        List<DetectedIssueResult> issues;
        List<ToothStatusResult> toothStatuses;

        if (fluorescenceMode) {
            issues = convertPlaqueRegions(fluorescenceStatuses);
            toothStatuses = convertFluorescenceToothStatuses(fluorescenceStatuses);
        } else {
            issues = taskResult.getDetectedIssues() == null
                    ? List.of()
                    : taskResult.getDetectedIssues().stream()
                            .map(this::convertDetectedIssue)
                            .toList();

            toothStatuses = reportResult.getToothStatuses() == null
                    ? List.of()
                    : reportResult.getToothStatuses().stream()
                            .map(this::convertToothStatus)
                            .toList();
        }

        // 2.3 부터 UV 구역 점수도 FastAPI 가 계산한다(fluorescenceZoneScore). 그 전 버전은 필드가 없으므로
        // 점수 필드를 비워 Spring(ScoreCalculator)이 계산하게 둔다. 판별 기준은 fluorescenceZoneValid 의 존재.
        boolean uvScoredByFastApi = fluorescenceMode && reportResult.getFluorescenceZoneValid() != null;
        Double zoneScore;
        Boolean zoneValid;
        String scoreVersion;
        if (!fluorescenceMode) {
            zoneScore = reportResult.getZoneScore();
            zoneValid = Boolean.TRUE.equals(reportResult.getZoneValid());
            scoreVersion = reportResult.getScoreVersion();
        } else if (uvScoredByFastApi) {
            zoneScore = reportResult.getFluorescenceZoneScore();
            zoneValid = Boolean.TRUE.equals(reportResult.getFluorescenceZoneValid());
            scoreVersion = reportResult.getScoreVersion();
        } else {
            zoneScore = null;
            zoneValid = null;
            scoreVersion = null;
        }

        Double totalCalculusRatio = 0.0;
        Double totalPlaqueRatio = 0.0;

        if (reportResult.getSummary() != null) {
            if (reportResult.getSummary().getTotalCalculusRatio() != null) {
                totalCalculusRatio =
                        reportResult.getSummary().getTotalCalculusRatio();
            }
            // 형광 치태 비율은 모델 기반 totalPlaqueRatio 와 산출 방식이 다른 별도 필드지만,
            // 저장/점수/리포트는 "치태 비율" 하나만 다루므로 여기서 같은 자리에 싣는다.
            // (한 이미지에 두 값이 동시에 채워지는 경우는 없다)
            Double plaqueRatio = fluorescenceMode
                    ? reportResult.getSummary().getTotalFluorescencePlaqueRatio()
                    : reportResult.getSummary().getTotalPlaqueRatio();
            if (plaqueRatio != null) {
                totalPlaqueRatio = plaqueRatio;
            }
        }

        // 검출 치아 수: 2.3 은 UV 에도 report.detectedToothCount 를 채워 준다(구버전 UV 는 0 으로 와서 못 쓴다).
        // 폴백은 DETECTED 상태 치아 수, 그것도 없으면 폴리곤 세그멘테이션 개수.
        boolean reportCountUsable = reportResult.getDetectedToothCount() != null
                && (!fluorescenceMode || uvScoredByFastApi);
        long detectedStatusCount = toothStatuses.stream()
                .filter(t -> t.getStatus() == null || t.getStatus() == ToothDetectionStatus.DETECTED)
                .count();
        Integer detectedToothCount = reportCountUsable
                ? reportResult.getDetectedToothCount()
                : (toothStatuses.isEmpty() ? teeth.size() : (int) detectedStatusCount);

        return AiAnalyzeResponse.builder()
                .scanImageId(scanImageId)
                .taskId(taskId)
                .viewType(requestViewType)
                .status("COMPLETED")
                .teeth(teeth)
                .issues(issues)
                .zoneScore(zoneScore)
                .zoneValid(zoneValid)
                .scoreVersion(scoreVersion)
                .detectedToothCount(detectedToothCount)
                .expectedToothCount(reportResult.getExpectedToothCount())
                .coverageRatio(reportResult.getCoverageRatio())
                .calculusCrossCheck(calculusCrossCheck)
                .overlay(convertOverlay(reportResult))

                // 치아 단위 원시 상태
                .toothStatuses(toothStatuses)

                // 병변 타입별 요약 비율
                .totalCalculusRatio(totalCalculusRatio)
                .totalPlaqueRatio(totalPlaqueRatio)
                .build();
    }

    /**
     * plaque-fluorescence 응답 → 치석 2차 검증 진단 정보.
     * 치아별 calculusExcludedPixels 도 함께 담아 analysis_result.calculus_cross_check_json 에 저장한다.
     */
    public CalculusCrossCheckResult convertCrossCheck(FastApiPlaqueFluorescenceResponse response) {
        FastApiCalculusCrossCheck crossCheck = response.getCalculusCrossCheck();
        List<FastApiFluorescenceToothStatus> statuses =
                response.getToothStatuses() == null ? List.of() : response.getToothStatuses();

        if (crossCheck == null && statuses.isEmpty()) {
            return null;
        }

        List<CalculusCrossCheckResult.ToothExclusion> teeth = statuses.stream()
                .map(status -> CalculusCrossCheckResult.ToothExclusion.builder()
                        .areaId(status.getAreaId())
                        .toothNumber(status.getToothNumber())
                        .calculusExcludedPixels(status.getCalculusExcludedPixels())
                        .build())
                .toList();

        return CalculusCrossCheckResult.builder()
                .applied(crossCheck != null && Boolean.TRUE.equals(crossCheck.getApplied()))
                .sourceTaskId(crossCheck == null ? null : crossCheck.getSourceTaskId())
                .matchedTeeth(crossCheck == null || crossCheck.getMatchedTeeth() == null
                        ? List.of() : crossCheck.getMatchedTeeth())
                .unmatchedTeeth(crossCheck == null || crossCheck.getUnmatchedTeeth() == null
                        ? List.of() : crossCheck.getUnmatchedTeeth())
                .reason(crossCheck == null ? "calculusCrossCheck 응답 없음" : crossCheck.getReason())
                .calculusPixels(crossCheck == null ? null : crossCheck.getCalculusPixels())
                .teeth(teeth)
                .build();
    }

    /**
     * 오버레이는 보조 산출물이라 디코딩에 실패해도 분석을 실패시키지 않고 null 로 둔다.
     */
    private OverlayImageResult convertOverlay(FastApiResultData reportResult) {
        FastApiOverlay overlay = reportResult.getOverlay();
        String encoded = overlay == null ? null : overlay.getImage();
        if (encoded == null || encoded.isBlank()) {
            return null;
        }

        String payload = encoded.trim();
        int comma = payload.indexOf(',');
        if (payload.startsWith("data:") && comma > 0) {
            payload = payload.substring(comma + 1);
        }

        try {
            return OverlayImageResult.builder()
                    .png(Base64.getDecoder().decode(payload))
                    .width(overlay.getWidth())
                    .height(overlay.getHeight())
                    .build();
        } catch (IllegalArgumentException e) {
            log.warn("[AI_OVERLAY] overlayImage base64 디코딩 실패 → 오버레이 없이 진행. length={}", encoded.length(), e);
            return null;
        }
    }

    private ToothAreaResult convertToothArea(FastApiToothArea area) {
        Integer toothNumber = area.getToothNumber();

        return ToothAreaResult.builder()
                .areaId(area.getAreaId())
                .toothNumber(toothNumber)
                .templateRegionId(convertTemplateRegionId(toothNumber))
                .polygon(convertPoints(area.getPolygon()))
                .build();
    }

    private DetectedIssueResult convertDetectedIssue(FastApiDetectedIssue issue) {
        return DetectedIssueResult.builder()
                .toothNumber(issue.getToothNumber())
                .templateRegionId(convertTemplateRegionId(issue.getToothNumber()))
                .lesionType(convertLesionType(issue.getIssueType()))
                .confidence(issue.getConfidence())
                .polygon(convertPoints(issue.getPolygon()))
                .build();
    }

    /**
     * 백색광(모델 기반) 치아 상태 1건 변환.
     *
     * <p>2.3 부터 기대 치아 전부가 오고 미검출 치아는 {@code status=NOT_DETECTED}, {@code riskLevel="UNKNOWN"},
     * {@code areaRatio=null} 이다. 예전엔 riskLevel 을 무조건 enum 으로 바꾸다 UNKNOWN 에서 예외가 나
     * 기대 치아 하나만 안 잡혀도 구역 분석이 통째로 실패했다. 검출된 치아만 엄격히 변환하고,
     * 나머지는 상태만 남긴 채 점수 필드를 비운다(채점·집계는 DETECTED 만 센다).
     */
    private ToothStatusResult convertToothStatus(FastApiToothStatus status) {
        ToothDetectionStatus detection =
                convertDetectionStatus(status.getStatus(), status.getAreaRatio() != null);
        boolean detected = detection == ToothDetectionStatus.DETECTED;

        return ToothStatusResult.builder()
                .toothNumber(status.getToothNumber())
                .templateRegionId(convertTemplateRegionId(status.getToothNumber()))
                .status(detection)
                .lesionType(convertLesionType(status.getLesionType()))
                .areaRatio(detected ? status.getAreaRatio() : null)
                .toothScore(detected ? status.getToothScore() : null)
                .riskLevel(detected ? convertRiskLevel(status.getRiskLevel()) : null)
                .build();
    }

    /**
     * UV 형광 치아별 결과 → 치아 단위 상태.
     *
     * <p>치석 결과와 같은 자리에 실어 보내야 점수 계산({@code ScoreCalculator})과
     * AnalysisToothArea 저장이 광원과 무관하게 그대로 동작한다.
     *
     * <p>2.3 은 기대 치아 전부를 status(DETECTED/NOT_DETECTED/SKIPPED)와 함께 주고 toothScore/riskLevel 도
     * 계산해 준다. 구버전은 status 가 없어 {@code skipped} 로 SKIPPED 를 판정하고 점수는 Spring 이 낸다.
     * SKIPPED(치아 픽셀 부족)·NOT_DETECTED 행은 상태만 남기고 점수 필드를 비운다 — 채점에 넣으면
     * "치태 0% 인 건강한 치아"로 오인돼 구역 점수가 부풀려진다.
     */
    private List<ToothStatusResult> convertFluorescenceToothStatuses(
            List<FastApiFluorescenceToothStatus> statuses
    ) {
        return statuses.stream()
                .filter(status -> status.getToothNumber() != null)
                .map(status -> {
                    ToothDetectionStatus detection = fluorescenceDetectionStatus(status);
                    boolean detected = detection == ToothDetectionStatus.DETECTED;
                    double areaRatio = status.getPlaqueRatio() == null
                            ? 0.0
                            : status.getPlaqueRatio();
                    RiskLevel riskLevel = null;
                    if (detected) {
                        riskLevel = status.getRiskLevel() != null && !status.getRiskLevel().isBlank()
                                ? convertRiskLevel(status.getRiskLevel())
                                : riskLevelOf(areaRatio);
                    }
                    return ToothStatusResult.builder()
                            .toothNumber(status.getToothNumber())
                            .templateRegionId(convertTemplateRegionId(status.getToothNumber()))
                            .status(detection)
                            .lesionType(LesionType.PLAQUE)
                            .areaRatio(detected ? areaRatio : null)
                            .toothScore(detected ? status.getToothScore() : null)
                            .riskLevel(riskLevel)
                            .build();
                })
                .toList();
    }

    /** 2.3 status 문자열 우선, 없으면(구버전) skipped 플래그로 판정. */
    private ToothDetectionStatus fluorescenceDetectionStatus(FastApiFluorescenceToothStatus status) {
        if (status.getStatus() != null && !status.getStatus().isBlank()) {
            return convertDetectionStatus(status.getStatus(), !Boolean.TRUE.equals(status.getSkipped()));
        }
        return Boolean.TRUE.equals(status.getSkipped())
                ? ToothDetectionStatus.SKIPPED
                : ToothDetectionStatus.DETECTED;
    }

    /**
     * status 문자열 → enum. 구버전(null)은 전부 검출된 치아였으므로 DETECTED.
     * 모르는 값이 오면 실패시키지 않고 {@code hasMeasurement} 로 보수적으로 판정한다.
     */
    private ToothDetectionStatus convertDetectionStatus(String status, boolean hasMeasurement) {
        if (status == null || status.isBlank()) {
            return hasMeasurement ? ToothDetectionStatus.DETECTED : ToothDetectionStatus.NOT_DETECTED;
        }
        try {
            return ToothDetectionStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warn("FastAPI가 알 수 없는 tooth status 를 반환했습니다. status={} → 측정값 유무로 판정", status);
            return hasMeasurement ? ToothDetectionStatus.DETECTED : ToothDetectionStatus.NOT_DETECTED;
        }
    }

    /**
     * UV 형광 치태 영역(contour) → 병변 목록.
     * 색 기반 판정이라 모델 confidence 가 없으므로 confidence 는 null 로 둔다.
     */
    private List<DetectedIssueResult> convertPlaqueRegions(
            List<FastApiFluorescenceToothStatus> statuses
    ) {
        return statuses.stream()
                .filter(status -> status.getToothNumber() != null)
                .filter(status -> status.getPlaqueRegions() != null)
                .flatMap(status -> status.getPlaqueRegions().stream()
                        .map(region -> convertPlaqueRegion(status.getToothNumber(), region)))
                .toList();
    }

    private DetectedIssueResult convertPlaqueRegion(Integer toothNumber, FastApiPlaqueRegion region) {
        return DetectedIssueResult.builder()
                .toothNumber(toothNumber)
                .templateRegionId(convertTemplateRegionId(toothNumber))
                .lesionType(LesionType.PLAQUE)
                .polygon(convertPoints(region.getPolygon()))
                .build();
    }

    /**
     * areaRatio(%) → 위험 단계.
     *
     * <p>모델 기반 결과는 FastAPI 가 riskLevel 을 내려주지만 형광 치태 결과에는 없어서
     * Spring 이 판정한다. 임계값은 {@link ScoreCalculator} 한 곳에서 관리한다(FastAPI 의
     * {@code RISK_*_THRESHOLD} 와 동일, 한쪽을 바꾸면 반드시 다른 쪽도 함께 바꿀 것).
     */
    private RiskLevel riskLevelOf(double areaRatio) {
        return ScoreCalculator.riskLevelOfAreaRatio(areaRatio);
    }

    private List<PolygonPoint> convertPoints(List<FastApiPoint> points) {
        if (points == null) {
            return List.of();
        }

        return points.stream()
                .map(point -> PolygonPoint.builder()
                        .x(point.getX())
                        .y(point.getY())
                        .build())
                .toList();
    }

    private LesionType convertLesionType(String lesionType) {
        if (lesionType == null || lesionType.isBlank()) {
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }

        try {
            return LesionType.valueOf(lesionType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.error("FastAPI가 알 수 없는 lesionType을 반환했습니다. lesionType={}", lesionType);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }

    private RiskLevel convertRiskLevel(String riskLevel) {
        if (riskLevel == null || riskLevel.isBlank()) {
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }

        try {
            return RiskLevel.valueOf(riskLevel.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.error("FastAPI가 알 수 없는 riskLevel을 반환했습니다. riskLevel={}", riskLevel);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }

    private String convertTemplateRegionId(Integer toothNumber) {
        return toothNumber == null ? null : "tooth_" + toothNumber;
    }
}
