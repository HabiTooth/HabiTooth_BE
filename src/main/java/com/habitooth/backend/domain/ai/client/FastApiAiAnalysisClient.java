package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.fastapi.FastApiBaseResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiCalculusCrossCheck;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPlaqueFluorescenceResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiQualityCheckResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiQualityDetail;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskInitResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResultResponse;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
    private final FastApiResponseConverter converter = new FastApiResponseConverter();

    /** report/generate 에 결과 오버레이 PNG 를 요청할지. 구버전 FastAPI 는 폼 필드를 무시하므로 켜 둬도 무해하다. */
    private final boolean includeOverlay;

    @Autowired
    public FastApiAiAnalysisClient(
            WebClient aiWebClient,
            @Value("${ai.server.include-overlay:true}") boolean includeOverlay
    ) {
        this.aiWebClient = aiWebClient;
        this.includeOverlay = includeOverlay;
    }

    /** 오버레이 요청을 켠 기본 구성. 테스트용. */
    public FastApiAiAnalysisClient(WebClient aiWebClient) {
        this(aiWebClient, true);
    }

    @Override
    public String initTask(String missingTeethCsv, boolean demoMode) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        if (missingTeethCsv != null && !missingTeethCsv.isBlank()) {
            body.add("missing_teeth", missingTeethCsv);
        }
        if (demoMode) {
            body.add("demo_mode", "true");
        }

        FastApiTaskInitResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/task/init")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(body))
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

    @Override
    public AiAnalyzeResponse analyzeWhite(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId
    ) {
        // 1. 이미지 전처리 (light_type 으로 2단계 치아 세그 가중치 선택)
        preprocess(taskId, imageResource, filename, viewType, LightType.WHITE_LIGHT);

        // 2. 치아 영역 및 FDI 번호 검출 (결손치는 task/init 에서 등록됨)
        predictToothArea(taskId);

        // 3. 치석 분석 — confidence threshold 적용과 치아별 areaRatio/toothScore/zoneScore
        //    계산은 FastAPI 가 단독으로 담당한다. Spring 은 다시 거르거나 재계산하지 않는다.
        predictCalculus(taskId);

        // 4. 점수 리포트 생성
        FastApiReportResponse reportResponse = generateReport(taskId, sessionId);

        // 5. polygon 등 시각화용 상세 결과 조회 (v12 는 기본 응답에서 polygon 을 뺀다).
        //    cleanup 은 하지 않는다 — 같은 zone 의 UV 분석이 이 task 의 치석 결과를 읽어야 한다.
        FastApiTaskResultResponse taskResultResponse = getTaskResult(taskId);

        // 6. Spring 내부 응답 DTO로 변환
        return converter.convertToAnalyzeResponse(
                scanImageId,
                taskId,
                viewType,
                LightType.WHITE_LIGHT,
                taskResultResponse,
                reportResponse,
                null
        );
    }

    @Override
    public AiAnalyzeResponse analyzeUv(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId,
            String calculusTaskId
    ) {
        // UV 전용 치아 세그 가중치를 쓰려면 1단계(/preprocess)에 light_type=UV 를 넘겨야 한다.
        preprocess(taskId, imageResource, filename, viewType, LightType.UV_LIGHT);
        predictToothArea(taskId);

        // 3-B. UV 형광 치태 분석. report 가 UV 이미지 캐시를 비우므로 반드시 report 보다 먼저.
        //      calculusTaskId 를 주면 FastAPI 가 메모리의 백색광 치석 결과로 겹친 영역을 뺀다(§5.3).
        FastApiPlaqueFluorescenceResponse fluorescenceResponse =
                predictPlaqueFluorescence(taskId, calculusTaskId);

        FastApiReportResponse reportResponse = generateReport(taskId, sessionId);
        FastApiTaskResultResponse taskResultResponse = getTaskResult(taskId);

        return converter.convertToAnalyzeResponse(
                scanImageId,
                taskId,
                viewType,
                LightType.UV_LIGHT,
                taskResultResponse,
                reportResponse,
                converter.convertCrossCheck(fluorescenceResponse)
        );
    }

    @Override
    public void cleanupTask(String taskId) {
        if (taskId == null) {
            return;
        }

        try {
            FastApiTaskResultResponse response = callFastApi(
                    () -> aiWebClient.get()
                            .uri(uriBuilder -> uriBuilder
                                    .path("/api/ai/task/{taskId}/result")
                                    .queryParam("cleanup", true)
                                    .build(taskId))
                            .retrieve()
                            .bodyToMono(FastApiTaskResultResponse.class)
                            .block(),
                    ErrorCode.AI_RESULT_FETCH_FAILED
            );

            if (!Boolean.TRUE.equals(response.getIsSuccess())) {
                // report 전에 실패한 task 는 COMPLETED 가 아니라 FastAPI 가 지우지 않는다. 오류로 보지 않는다.
                log.info("[AI_CLEANUP] task 정리 생략. taskId={}, message={}", taskId, response.getMessage());
            }
        } catch (Exception e) {
            log.warn("[AI_CLEANUP] task 정리 호출 실패(무시). taskId={}", taskId, e);
        }
    }

    @Override
    public CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv,
            boolean demoMode
    ) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", imageResource)
                .filename(filename)
                .contentType(MediaType.IMAGE_JPEG);
        builder.part("zone", viewType.name());

        if (missingTeethCsv != null && !missingTeethCsv.isBlank()) {
            builder.part("missing_teeth", missingTeethCsv);
        }
        if (demoMode) {
            builder.part("demo_mode", "true");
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

    private void preprocess(
            String taskId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType
    ) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("task_id", taskId);
        builder.part("file", imageResource)
                .filename(filename)
                .contentType(MediaType.IMAGE_JPEG);

        if (viewType != null) {
            builder.part("zone", viewType.name());
        }

        String fastApiLightType = toFastApiLightType(lightType);
        if (fastApiLightType != null) {
            builder.part("light_type", fastApiLightType);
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

    private void predictCalculus(String taskId) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);
        body.add("mode", "CALCULUS");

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

    /**
     * UV 형광 기반 치태 분석
     */
    private FastApiPlaqueFluorescenceResponse predictPlaqueFluorescence(String taskId, String calculusTaskId) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);
        if (calculusTaskId != null) {
            body.add("calculus_task_id", calculusTaskId);
        }

        FastApiPlaqueFluorescenceResponse response = callFastApi(
                () -> aiWebClient.post()
                        .uri("/api/ai/predict/plaque-fluorescence")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(BodyInserters.fromMultipartData(body))
                        .retrieve()
                        .bodyToMono(FastApiPlaqueFluorescenceResponse.class)
                        .block(),
                ErrorCode.AI_PLAQUE_FAILED
        );

        if (!Boolean.TRUE.equals(response.getIsSuccess())) {
            log.warn("UV 형광 치태 분석 실패. taskId={}, message={}", taskId, response.getMessage());
            throw new AiAnalysisHandler(ErrorCode.AI_PLAQUE_FAILED);
        }

        FastApiCalculusCrossCheck crossCheck = response.getCalculusCrossCheck();
        if (crossCheck != null && !Boolean.TRUE.equals(crossCheck.getApplied())) {
            log.warn("[AI_UV] 치석 2차 검증 미적용. taskId={}, calculusTaskId={}, reason={}",
                    taskId, calculusTaskId, crossCheck.getReason());
        }

        return response;
    }

    private FastApiReportResponse generateReport(String taskId, Long sessionId) {
        LinkedMultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("task_id", taskId);
        if (sessionId != null) {
            body.add("session_id", String.valueOf(sessionId));
        }
        if (includeOverlay) {
            // 사용자용 오버레이: 범례 패널 없이 병변만 그린 PNG(base64)가 result.overlayImage 로 온다.
            body.add("include_overlay", "true");
        }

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
        
        // report 만 isSuccess 가 아니라 success + code(AI200/AI400/AI404) 로 응답한다.
        if (!Boolean.TRUE.equals(response.getSuccess())) {
            log.warn("AI 리포트 생성 실패. taskId={}, code={}, message={}",
                    taskId, response.getCode(), response.getMessage());
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_FAILED);
        }

        if (response.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        if (response.getResult().getDemoOutputDir() != null) {
            log.info("[AI_DEMO] taskId={} sessionId={} demoOutputDir={}",
                    taskId, sessionId, response.getResult().getDemoOutputDir());
        }

        return response;
    }

    private FastApiTaskResultResponse getTaskResult(String taskId) {
        FastApiTaskResultResponse response = callFastApi(
                () -> aiWebClient.get()
                        .uri(uriBuilder -> uriBuilder
                                .path("/api/ai/task/{taskId}/result")
                                .queryParam("include_geometry", true)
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