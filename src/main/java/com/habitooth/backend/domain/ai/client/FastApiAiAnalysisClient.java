package com.habitooth.backend.domain.ai.client;


import com.habitooth.backend.domain.ai.dto.fastapi.FastApiBaseResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiDetectedIssue;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPoint;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskInitResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResult;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResultResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiToothArea;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.PolygonPoint;
import com.habitooth.backend.domain.ai.dto.response.ToothAreaResult;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ViewType;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.extern.slf4j.Slf4j;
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

    private final double confidenceThreshold;

    public FastApiAiAnalysisClient(
            WebClient aiWebClient,
            @Value("${ai.analysis.calculus.confidence-threshold:0.5}") double confidenceThreshold
    ) {
        this.aiWebClient = aiWebClient;
        this.confidenceThreshold = confidenceThreshold;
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
        if (lightType == LightType.WHITE_LIGHT) {
            predictCalculus(taskId, lightType);
        }

        // 4. 최종 리포트 생성
        FastApiReportResponse reportResponse = generateReport(taskId);

        // 5. polygon 등 상세 분석 결과 조회
        FastApiTaskResultResponse taskResultResponse = getTaskResult(taskId);

        // 6. Spring 응답 DTO로 변환
        return convertToAnalyzeResponse(
                scanImageId,
                taskId,
                viewType,
                taskResultResponse,
                reportResponse
        );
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

        if (response == null || !Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new AiAnalysisHandler(ErrorCode.AI_RESULT_FETCH_FAILED);
        }

        if (response.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        return response;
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

    private void preprocess(String taskId, Resource imageResource, String filename, ViewType viewType) {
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

        if (!Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_FAILED);
        }

        if(response.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        return response;
    }

    private <T> T callFastApi(
            Supplier<T> supplier,
            ErrorCode errorCode
    ){
        try{
            T response = supplier.get();

            if(response == null){
                throw new AiAnalysisHandler(errorCode);
            }
            return response;
        }catch (AiAnalysisHandler e) {
            throw e;

        } catch (WebClientRequestException e) {
            log.error("FastAPI 서버 연결 실패", e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_UNAVAILABLE);

        } catch (WebClientResponseException e) {
            log.error("FastAPI 응답 오류. status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString(), e);
            throw new AiAnalysisHandler(errorCode);

        } catch (Exception e) {
            log.error("FastAPI 서버 응답 처리 중 오류", e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }


    private void validateSuccess(FastApiBaseResponse response, ErrorCode errorCode) {
        if (response == null || !Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new AiAnalysisHandler(errorCode);
        }
    }

    private AiAnalyzeResponse convertToAnalyzeResponse(
            Long scanImageId,
            String taskId,
            ViewType viewType,
            FastApiTaskResultResponse taskResultResponse,
            FastApiReportResponse reportResponse
    ) {

         if (taskResultResponse == null
                || taskResultResponse.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        FastApiTaskResult taskResult = taskResultResponse.getResult();

        if (taskResult.getToothArea() == null
                || taskResult.getToothArea().isEmpty()) {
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

        return AiAnalyzeResponse.builder()
                .scanImageId(scanImageId)
                .taskId(taskId)
                .viewType(viewType)
                .status("COMPLETED")
                .teeth(teeth)
                .issues(issues)
                .totalScore(reportResponse.getResult().getTotalScore())
                .build();
    }

    private List<FastApiDetectedIssue> safeDetectedIssues(FastApiReportResponse response) {
        if (response.getResult().getDetectedIssues() == null) {
            return List.of();
        }

        return response.getResult().getDetectedIssues();
    }

    private ToothAreaResult convertToothArea(FastApiToothArea area) {
        // FastAPI 가 FDI 표준 번호(toothNumber)를 내려주면 그것을 사용하고,
        // zone 불명/과검출 등으로 미할당(null)이면 areaId 로 폴백한다.
        // 이렇게 해야 detectedIssues 의 FDI toothNumber 와 teeth 의 번호 체계가 일치해
        // 프론트(Three.js)에서 병변-치아 매칭(templateRegionId)이 깨지지 않는다.
        Integer toothNumber = (area.getToothNumber() != null)
                ? area.getToothNumber()
                : area.getAreaId();

        return ToothAreaResult.builder()
                .areaId(area.getAreaId())
                .toothNumber(toothNumber)
                .templateRegionId(convertTemplateRegionId(toothNumber))
                .polygon(convertPoints(area.getPolygon()))
                .build();
    }

    private DetectedIssueResult convertDetectedIssue(FastApiDetectedIssue issue) {
        LesionType lesionType = convertLesionType(issue.getIssueType());
        RiskLevel riskLevel = convertRiskLevel(issue.getConfidence());

        return DetectedIssueResult.builder()
                .toothNumber(issue.getToothNumber())
                .templateRegionId(convertTemplateRegionId(issue.getToothNumber()))
                .lesionType(lesionType)
                .confidence(issue.getConfidence())
                .riskLevel(riskLevel)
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

    private LesionType convertLesionType(String issueType) {
        if ("CALCULUS".equalsIgnoreCase(issueType)) {
            return LesionType.CALCULUS;
        }

        return LesionType.PLAQUE;
    }

    private RiskLevel convertRiskLevel(Double confidence) {
        if (confidence == null) {
            return RiskLevel.VERY_LOW;
        }

        if (confidence >= 0.9) {
            return RiskLevel.CRITICAL;
        }
        if (confidence >= 0.75) {
            return RiskLevel.HIGH;
        }
        if (confidence >= 0.5) {
            return RiskLevel.MEDIUM;
        }
        if (confidence >= 0.25) {
            return RiskLevel.LOW;
        }
        return RiskLevel.VERY_LOW;
    }


    private String convertTemplateRegionId(Integer toothNumber) {
        if (toothNumber == null) {
            return null;
        }
        return "tooth_" + toothNumber;
    }

    private boolean isValidIssue(FastApiDetectedIssue issue) {
        return issue.getConfidence() != null && issue.getConfidence() >= confidenceThreshold;
    }

    /**
     * 필터링 후 치석 이슈 기준으로 종합 점수를 재계산
     * FastAPI 의 산식(max(50, 100 - 이슈수 * 8))과 동일
     */
    private Integer resolveTotalScore(List<DetectedIssueResult> issues) {
        return Math.max(50, 100 - issues.size() * 8);
    }

    /**
     * 필터링된 치석 이슈 집합을 기준으로 소견 문구를 재생성
     */
    private String buildRecommendation(List<DetectedIssueResult> issues) {
        int issueCount = issues.size();

        if (issueCount == 0) {
            return "구강 검사 결과 특이 소견이 발견되지 않았습니다. 현재의 구강 위생 상태를 잘 유지하세요.";
        }

        long affectedTeeth = issues.stream()
                .map(DetectedIssueResult::getToothNumber)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        return String.format(
                "구강 검사 결과 치석이 %d개 부위에서 발견되었으며, 이는 약 %d개의 치아에 분포합니다. "
                        + "스케일링 주기를 확인하시고 올바른 양치질 가이드를 참고하세요.",
                issueCount, affectedTeeth);
    }

}