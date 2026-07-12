package com.habitooth.backend.domain.llm.client;

import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.llm.dto.LlmIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmPrevIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmReportResult;
import com.habitooth.backend.domain.llm.dto.eeve.EeveIssue;
import com.habitooth.backend.domain.llm.dto.eeve.EeveManagementItem;
import com.habitooth.backend.domain.llm.dto.eeve.EeveReportRequest;
import com.habitooth.backend.domain.llm.dto.eeve.EeveReportResponse;
import com.habitooth.backend.domain.llm.dto.eeve.EeveReportResult;
import com.habitooth.backend.domain.llm.dto.eeve.EeveRiskDetailItem;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.LlmReportHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.List;
import java.util.function.Supplier;

@Slf4j
@Component
public class EeveHttpClient implements LlmReportClient {

    private final WebClient llmWebClient;

    public EeveHttpClient(@Qualifier("llmWebClient") WebClient llmWebClient) {
        this.llmWebClient = llmWebClient;
    }

    @Override
    public LlmReportResult generateReport(List<LlmIssueInput> issues, List<LlmPrevIssueInput> prevIssues) {
        EeveReportRequest request = EeveReportRequest.builder()
                .issues(convertIssues(issues))
                .prevIssues(convertPrevIssues(prevIssues))
                .build();

        EeveReportResponse response = callEeve(
                () -> llmWebClient.post()
                        .uri("/api/llm/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(request)
                        .retrieve()
                        .bodyToMono(EeveReportResponse.class)
                        .block(),
                ErrorCode.LLM_REPORT_GENERATION_FAILED
        );

        if (!Boolean.TRUE.equals(response.getIsSuccess())) {
            throw new LlmReportHandler(ErrorCode.LLM_REPORT_GENERATION_FAILED);
        }

        if (response.getResult() == null) {
            throw new LlmReportHandler(ErrorCode.LLM_REPORT_RESULT_EMPTY);
        }

        return convertToResult(response.getResult());
    }

    private List<EeveIssue> convertIssues(List<LlmIssueInput> issues) {
        return issues.stream()
                .map(i -> EeveIssue.builder()
                        .toothNumber(i.getToothNumber())
                        .lesionType(i.getLesionType().name())
                        .confidence(i.getConfidence())
                        .riskLevel(i.getRiskLevel().name())
                        .build())
                .toList();
    }

    private List<List<Object>> convertPrevIssues(List<LlmPrevIssueInput> prevIssues) {
        if (prevIssues == null) {
            return null;
        }

        return prevIssues.stream()
                .map(p -> List.<Object>of(p.getToothNumber(), p.getLesionType().name()))
                .toList();
    }

    private LlmReportResult convertToResult(EeveReportResult result) {
        List<LlmReportResult.RiskDetailItem> riskDetail = result.getRiskDetail() == null
                ? List.of()
                : result.getRiskDetail().stream()
                        .map(this::convertRiskDetailItem)
                        .toList();

        List<LlmReportResult.ManagementItem> management = result.getManagement() == null
                ? List.of()
                : result.getManagement().stream()
                        .map(this::convertManagementItem)
                        .toList();

        return LlmReportResult.builder()
                .riskDetail(riskDetail)
                .management(management)
                .disclaimer(result.getDisclaimer())
                .build();
    }

    private LlmReportResult.RiskDetailItem convertRiskDetailItem(EeveRiskDetailItem item) {
        return LlmReportResult.RiskDetailItem.builder()
                .title(item.getTitle())
                .detail(item.getDetail())
                .riskLevel(convertRiskLevel(item.getRiskLevel()))
                .build();
    }

    private LlmReportResult.ManagementItem convertManagementItem(EeveManagementItem item) {
        return LlmReportResult.ManagementItem.builder()
                .title(item.getTitle())
                .detail(item.getDetail())
                .build();
    }

    private RiskLevel convertRiskLevel(String riskLevel) {
        if (riskLevel == null) {
            return null;
        }

        try {
            return RiskLevel.valueOf(riskLevel);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private <T> T callEeve(Supplier<T> supplier, ErrorCode errorCode) {
        try {
            T response = supplier.get();

            if (response == null) {
                throw new LlmReportHandler(errorCode);
            }
            return response;
        } catch (LlmReportHandler e) {
            throw e;

        } catch (WebClientRequestException e) {
            log.error("EEVE 서버 연결 실패", e);
            throw new LlmReportHandler(ErrorCode.LLM_SERVER_UNAVAILABLE);

        } catch (WebClientResponseException e) {
            log.error("EEVE 응답 오류. status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString(), e);
            throw new LlmReportHandler(errorCode);

        } catch (Exception e) {
            log.error("EEVE 서버 응답 처리 중 오류", e);
            throw new LlmReportHandler(ErrorCode.LLM_SERVER_RESPONSE_ERROR);
        }
    }
}
