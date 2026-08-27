package com.habitooth.backend.domain.llm.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.repository.AnalysisDetectedIssueRepository;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.llm.client.LlmReportClient;
import com.habitooth.backend.domain.llm.dto.LlmIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmPrevIssueInput;
import com.habitooth.backend.domain.llm.dto.LlmReportResult;
import com.habitooth.backend.domain.llm.dto.response.LlmReportResponse;
import com.habitooth.backend.domain.llm.entity.LlmReport;
import com.habitooth.backend.domain.llm.entity.LlmReportLog;
import com.habitooth.backend.domain.llm.repository.LlmReportLogRepository;
import com.habitooth.backend.domain.llm.repository.LlmReportRepository;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class LlmReportService {

    private final ScanSessionRepository scanSessionRepository;
    private final AnalysisDetectedIssueRepository analysisDetectedIssueRepository;
    private final LlmReportClient llmReportClient;
    private final LlmReportRepository llmReportRepository;
    private final LlmReportLogRepository llmReportLogRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public LlmReportResponse generateSessionLlmReport(Long userId, Long sessionId) {
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));
        if (!session.getUserId().equals(userId)) {
            throw new AiAnalysisHandler(ErrorCode.FORBIDDEN);
        }

        List<LlmIssueInput> issues = toLlmIssues(
                analysisDetectedIssueRepository.findAllBySessionId(sessionId)
        );
        List<LlmPrevIssueInput> prevIssues = resolvePrevIssues(session);

        String requestJson = toJson(new Object[]{issues, prevIssues});

        LlmReportResult result;
        try {
            result = llmReportClient.generateReport(issues, prevIssues);
        } catch (RuntimeException e) {
            saveLog(sessionId, false, requestJson, null, e.getMessage());
            throw e;
        }

        saveLog(sessionId, true, requestJson, toJson(result), null);
        saveOrUpdateReport(sessionId, result);

        return toResponse(sessionId, result);
    }

    private List<LlmPrevIssueInput> resolvePrevIssues(ScanSession session) {
        return scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullAndStartedAtBeforeOrderByStartedAtDesc(
                        session.getUserId(), ScanSessionStatus.COMPLETED, session.getStartedAt())
                .map(prevSession -> toLlmPrevIssues(
                        analysisDetectedIssueRepository.findAllBySessionId(prevSession.getId())
                ))
                .orElse(null);
    }

    private List<LlmIssueInput> toLlmIssues(List<AnalysisDetectedIssue> issues) {
        return issues.stream()
                .map(i -> LlmIssueInput.builder()
                        .toothNumber(i.getToothNumber())
                        .lesionType(i.getLesionType())
                        .confidence(i.getConfidence())
                        .riskLevel(i.getRiskLevel())
                        .build())
                .toList();
    }

    private List<LlmPrevIssueInput> toLlmPrevIssues(List<AnalysisDetectedIssue> issues) {
        return issues.stream()
                .filter(i -> i.getToothNumber() != null)
                .map(i -> LlmPrevIssueInput.builder()
                        .toothNumber(i.getToothNumber())
                        .lesionType(i.getLesionType())
                        .build())
                .toList();
    }

    private void saveOrUpdateReport(Long sessionId, LlmReportResult result) {
        LlmReport llmReport = llmReportRepository.findByScanSessionId(sessionId)
                .orElse(null);

        if (llmReport == null) {
            llmReportRepository.save(LlmReport.builder()
                    .scanSessionId(sessionId)
                    .riskDetailJson(toJson(result.getRiskDetail()))
                    .managementJson(toJson(result.getManagement()))
                    .disclaimer(result.getDisclaimer())
                    .build());
            return;
        }

        llmReport.update(toJson(result.getRiskDetail()), toJson(result.getManagement()), result.getDisclaimer());
    }

    private void saveLog(Long sessionId, boolean success, String requestJson, String responseJson, String errorMessage) {
        llmReportLogRepository.save(LlmReportLog.builder()
                .scanSessionId(sessionId)
                .success(success)
                .requestJson(requestJson)
                .responseJson(responseJson)
                .errorMessage(errorMessage)
                .build());
    }

    private LlmReportResponse toResponse(Long sessionId, LlmReportResult result) {
        List<LlmReportResponse.RiskDetail> riskDetail = result.getRiskDetail().stream()
                .map(item -> LlmReportResponse.RiskDetail.builder()
                        .title(item.getTitle())
                        .detail(item.getDetail())
                        .riskLevel(item.getRiskLevel())
                        .build())
                .toList();

        List<LlmReportResponse.Management> management = result.getManagement().stream()
                .map(item -> LlmReportResponse.Management.builder()
                        .title(item.getTitle())
                        .detail(item.getDetail())
                        .build())
                .toList();

        return LlmReportResponse.builder()
                .sessionId(sessionId)
                .riskDetail(riskDetail)
                .management(management)
                .disclaimer(result.getDisclaimer())
                .build();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.warn("LLM 리포트 로그 직렬화 실패", e);
            return "{}";
        }
    }
}
