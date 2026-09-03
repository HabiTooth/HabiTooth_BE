package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.fastapi.FastApiBaseResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiDetectedIssue;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPoint;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiQualityCheckResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiQualityDetail;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskInitResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResult;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResultResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiToothArea;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.dto.response.ToothAreaResult;
import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

@Slf4j
@Component
public class FastApiAiAnalysisClient implements AiAnalysisClient {

    private final WebClient aiWebClient;

    public FastApiAiAnalysisClient(WebClient aiWebClient) {
        this.aiWebClient = aiWebClient;
    }

    @Override
    public AiAnalyzeResponse analyze(
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType
    ) {
        String taskId = initializeTask();

        // 1. 이미지 전처리
        preprocess(taskId, imageResource, filename, viewType);

        // 2. 치아 영역 및 FDI 번호 검출
        predictToothArea(taskId);

        // 3. 치석 분석
        // confidence threshold 적용과 치아별 areaRatio/riskLevel 계산은
        // FastAPI가 단독으로 담당한다.
        if (lightType == LightType.WHITE_LIGHT) {
            predictCalculus(taskId, lightType);
        }

        // 4. 점수 리포트 생성
        FastApiReportResponse reportResponse = generateReport(taskId);

        // 5. polygon 등 시각화용 상세 결과 조회
        FastApiTaskResultResponse taskResultResponse = getTaskResult(taskId);

        // 6. Spring 내부 응답 DTO로 변환
        return convertToAnalyzeResponse(
                scanImageId,
                taskId,
                viewType,
                taskResultResponse,
                reportResponse
        );
    }

    @Override
    public CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv
    ) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", imageResource)
                .filename(filename)
                .contentType(MediaType.IMAGE_JPEG);
        builder.part("zone", viewType.name());

        if (missingTeethCsv != null && !missingTeethCsv.isBlank()) {
            builder.part("missing_teeth", missingTeethCsv);
        }

        String fastApiLightType = toFastApiLightType(lightType);
        if (fastApiLightType != null) {
            builder.part("light_type", fastApiLightType);
        }

        // 네트워크 단절/타임아웃/알 수 없는 응답은 전부 AI_QUALITY_CHECK_UNAVAILABLE 로
        // 수렴시킨다 — 호출부(AiAnalysisService)가 이 코드만 보고 fail-open 여부를 판단한다.
        FastApiQualityCheckResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/capture/quality-check")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(builder.build()))
                        .retrieve()
                        .bodyToMono(FastApiQualityCheckResponse.class)
                        .block(),
                ErrorCode.AI_QUALITY_CHECK_UNAVAILABLE
        );

        // isSuccess=false 는 인프라 장애가 아니라 우리 쪽 요청 자체가 잘못됐다는 뜻
        // (예: 알 수 없는 zone). fail-open 대상이 아니라 그대로 에러로 전파한다.
        if (!Boolean.TRUE.equals(response.getIsSuccess())) {
            log.warn("품질 판정 요청이 FastAPI 에서 거부됨. zone={}, message={}", viewType, response.getMessage());
            throw new AiAnalysisHandler(ErrorCode.AI_QUALITY_CHECK_INVALID_REQUEST);
        }

        return convertToCaptureQualityResponse(response);
    }

    private String toFastApiLightType(LightType lightType) {
        if (lightType == null) {
            return null;
        }
        return switch (lightType) {
            case WHITE_LIGHT -> "WHITE";
            case UV_LIGHT -> "UV";
        };
    }

    private CaptureQualityResponse convertToCaptureQualityResponse(FastApiQualityCheckResponse response) {
        CaptureQualityResponse.CaptureQualityResponseBuilder builder = CaptureQualityResponse.builder()
                .needsRetake(Boolean.TRUE.equals(response.getNeedsRetake()))
                .reason(response.getReason())
                .message(response.getMessage());

        FastApiQualityDetail detail = response.getDetail();
        if (detail != null) {
            builder.detail(CaptureQualityResponse.QualityDetail.builder()
                    .blurScore(detail.getBlurScore())
                    .blurThreshold(detail.getBlurThreshold())
                    .lightType(detail.getLightType())
                    .detectedCount(detail.getDetectedCount())
                    .expectedCount(detail.getExpectedCount())
                    .meanConfidence(detail.getMeanConfidence())
                    .minConfidence(detail.getMinConfidence())
                    .coverageRatio(detail.getCoverageRatio())
                    .borderTouchingCount(detail.getBorderTouchingCount())
                    .build());
        }

        return builder.build();
    }

    private String initializeTask() {
        FastApiTaskInitResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/task/init")
                        .retrieve()
                        .bodyToMono(FastApiTaskInitResponse.class)
                        .block(),
                ErrorCode.AI_TASK_INIT_FAILED
        );

        if (response.getTaskId() == null || response.getTaskId().isBlank()) {
            throw new AiAnalysisHandler(ErrorCode.AI_TASK_INIT_FAILED);
        }

        return response.getTaskId();
    }

    private void preprocess(
            String taskId,
            Resource imageResource,
            String filename,
            ViewType viewType
    ) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("task_id", taskId);
        builder.part("file", imageResource)
                .filename(filename)
                .contentType(MediaType.IMAGE_JPEG);

        if (viewType != null) {
            builder.part("zone", viewType.name());
        }

        FastApiBaseResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/preprocess")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(builder.build()))
                        .retrieve()
                        .bodyToMono(FastApiBaseResponse.class)
                        .block(),
                ErrorCode.AI_PREPROCESS_FAILED
        );

        validateSuccess(response, ErrorCode.AI_PREPROCESS_FAILED);
    }

    private void predictToothArea(String taskId) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);

        FastApiBaseResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/predict/tooth-area")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(body))
                        .retrieve()
                        .bodyToMono(FastApiBaseResponse.class)
                        .block(),
                ErrorCode.AI_TOOTH_AREA_FAILED
        );

        validateSuccess(response, ErrorCode.AI_TOOTH_AREA_FAILED);
    }

    private void predictCalculus(String taskId, LightType lightType) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);
        body.add("mode", lightType.name());

        FastApiBaseResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/predict/calculus")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(body))
                        .retrieve()
                        .bodyToMono(FastApiBaseResponse.class)
                        .block(),
                ErrorCode.AI_CALCULUS_FAILED
        );

        validateSuccess(response, ErrorCode.AI_CALCULUS_FAILED);
    }

    private FastApiReportResponse generateReport(String taskId) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);

        FastApiReportResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/report/generate")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(body))
                        .retrieve()
                        .bodyToMono(FastApiReportResponse.class)
                        .block(),
                ErrorCode.AI_REPORT_FAILED
        );
        
        if (!Boolean.TRUE.equals(response.getSuccess())) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_FAILED);
        }

        if (response.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        return response;
    }

    private FastApiTaskResultResponse getTaskResult(String taskId) {
        FastApiTaskResultResponse response = callFastApi(
                () -> aiWebClient.get()
                        .uri(uriBuilder -> uriBuilder
                                .path("/api/ai/task/{taskId}/result")
                                .build(taskId))
                        .retrieve()
                        .bodyToMono(FastApiTaskResultResponse.class)
                        .block(),
                ErrorCode.AI_RESULT_FETCH_FAILED
        );

        if (!Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new AiAnalysisHandler(ErrorCode.AI_RESULT_FETCH_FAILED);
        }

        if (response.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        return response;
    }

    private AiAnalyzeResponse convertToAnalyzeResponse(
            Long scanImageId,
            String taskId,
            ViewType requestViewType,
            FastApiTaskResultResponse taskResultResponse,
            FastApiReportResponse reportResponse
    ) {
        FastApiTaskResult taskResult = taskResultResponse.getResult();
        var reportResult = reportResponse.getResult();

        if (taskResult.getToothArea() == null || taskResult.getToothArea().isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.AI_TOOTH_AREA_EMPTY);
        }


        List<ToothAreaResult> teeth = taskResult.getToothArea().stream()
                .map(this::convertToothArea)
                .toList();

        List<DetectedIssueResult> issues =
                taskResult.getDetectedIssues() == null
                        ? List.of()
                        : taskResult.getDetectedIssues().stream()
                                .map(this::convertDetectedIssue)
                                .toList();

        List<ToothStatusResult> toothStatuses =
                reportResult.getToothStatuses() == null
                        ? List.of()
                        : reportResult.getToothStatuses().stream()
                                .map(status -> ToothStatusResult.builder()
                                        .toothNumber(status.getToothNumber())
                                        .templateRegionId(
                                                convertTemplateRegionId(status.getToothNumber()))
                                        .lesionType(convertLesionType(status.getLesionType()))
                                        .areaRatio(status.getAreaRatio())
                                        .riskLevel(convertRiskLevel(status.getRiskLevel()))
                                        .build())
                                .toList();

        Double totalCalculusRatio = 0.0;
        Double totalPlaqueRatio = 0.0;

        if (reportResult.getSummary() != null) {
            if (reportResult.getSummary().getTotalCalculusRatio() != null) {
                totalCalculusRatio =
                        reportResult.getSummary().getTotalCalculusRatio();
            }
            if (reportResult.getSummary().getTotalPlaqueRatio() != null) {
                totalPlaqueRatio =
                        reportResult.getSummary().getTotalPlaqueRatio();
            }
        }

        return AiAnalyzeResponse.builder()
                .scanImageId(scanImageId)
                .taskId(taskId)
                .viewType(requestViewType)
                .status("COMPLETED")
                .teeth(teeth)
                .issues(issues)
                .totalScore(reportResult.getTotalScore())
                // 채점 기준 치아 수 = FDI 확정 toothStatuses 개수.
                // (없으면 폴리곤 세그멘테이션 개수로 폴백)
                .detectedToothCount(toothStatuses.isEmpty() ? teeth.size() : toothStatuses.size())

                // 치아 단위 원시 상태
                .toothStatuses(toothStatuses)

                // 병변 타입별 요약 비율
                .totalCalculusRatio(totalCalculusRatio)
                .totalPlaqueRatio(totalPlaqueRatio)
                .build();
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

    private void validateSuccess(FastApiBaseResponse response, ErrorCode errorCode) {
        if (response == null || !Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new AiAnalysisHandler(errorCode);
        }
    }

    private <T> T callFastApi(
            Supplier<T> supplier,
            ErrorCode errorCode
    ) {
        try {
            T response = supplier.get();

            if (response == null) {
                throw new AiAnalysisHandler(errorCode);
            }

            return response;

        } catch (AiAnalysisHandler e) {
            throw e;

        } catch (WebClientRequestException e) {
            log.error("FastAPI 서버 연결 실패", e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_UNAVAILABLE);

        } catch (WebClientResponseException e) {
            log.error(
                    "FastAPI 응답 오류. status={}, body={}",
                    e.getStatusCode(),
                    e.getResponseBodyAsString(),
                    e
            );
            throw new AiAnalysisHandler(errorCode);

        } catch (Exception e) {
            log.error("FastAPI 서버 응답 처리 중 오류", e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }
}