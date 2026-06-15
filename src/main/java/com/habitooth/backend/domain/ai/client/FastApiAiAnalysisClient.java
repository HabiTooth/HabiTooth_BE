package com.habitooth.backend.domain.ai.client;


import com.habitooth.backend.domain.ai.dto.fastapi.FastApiBaseResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiDetectedIssue;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPoint;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskInitResponse;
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
import java.util.function.Supplier;

import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class FastApiAiAnalysisClient implements AiAnalysisClient {

    private final WebClient aiWebClient;

    @Override
    public AiAnalyzeResponse analyze(
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType
    ) {
        String taskId = initializeTask();

        preprocess(taskId, imageResource, filename);

        predictToothArea(taskId);

        if (lightType == LightType.WHITE_LIGHT) {
            predictCalculus(taskId, lightType);
        }

        FastApiReportResponse reportResponse = generateReport(taskId);

        return convertToAnalyzeResponse(
                scanImageId,
                taskId,
                viewType,
                reportResponse
        );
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

    private void preprocess(String taskId, Resource imageResource, String filename) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("task_id", taskId);
        builder.part("file", imageResource)
                .filename(filename)
                .contentType(MediaType.IMAGE_JPEG);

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
            FastApiReportResponse reportResponse
    ) {

        if(reportResponse.getResult() == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        if(reportResponse.getResult().getToothArea() == null
                || reportResponse.getResult().getToothArea().isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.AI_TOOTH_AREA_EMPTY);
        }

        List<ToothAreaResult> teeth = reportResponse.getResult().getToothArea().stream()
                .map(this::convertToothArea)
                .toList();

        List<DetectedIssueResult> issues = safeDetectedIssues(reportResponse).stream()
                .filter(this::isValidIssue)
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
                .recommendation(reportResponse.getResult().getRecommendation())
                .build();
    }

    private List<FastApiDetectedIssue> safeDetectedIssues(FastApiReportResponse response) {
        if (response.getResult().getDetectedIssues() == null) {
            return List.of();
        }

        return response.getResult().getDetectedIssues();
    }

    private ToothAreaResult convertToothArea(FastApiToothArea area) {
        Integer temporaryToothNumber = area.getAreaId();

        return ToothAreaResult.builder()
                .areaId(area.getAreaId())
                .toothNumber(temporaryToothNumber)
                .templateRegionId(convertTemplateRegionId(temporaryToothNumber))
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
            return RiskLevel.NORMAL;
        }

        if (confidence >= 0.8) {
            return RiskLevel.DANGER; }

        if (confidence >= 0.5) {
            return RiskLevel.CAUTION;
        }

        return RiskLevel.NORMAL;
    }


    private String convertTemplateRegionId(Integer toothNumber) {
        if (toothNumber == null) {
            return null;
        }
        return "tooth_" + toothNumber;
    }

    private boolean isValidIssue(FastApiDetectedIssue issue) {
        return issue.getConfidence() != null && issue.getConfidence() >= 0.5;
    }

}