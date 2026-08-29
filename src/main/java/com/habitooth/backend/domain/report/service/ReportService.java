package com.habitooth.backend.domain.report.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.report.converter.ReportConverter;
import com.habitooth.backend.domain.report.dto.response.SingleImageReportResponse;
import com.habitooth.backend.domain.scan.dto.response.SessionReportResponse;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReportService {

    private final AnalysisResultRepository analysisResultRepository;
    private final ScanSessionRepository scanSessionRepository;
    private final ToothStatusRepository toothStatusRepository;
    private final AnalysisDetectedIssueRepository analysisDetectedIssueRepository;
    private final ToothAggregationService toothAggregationService;
    private final ScanImageService scanImageService;

    @Transactional(readOnly = true)
    public SingleImageReportResponse getLatestSingleImageReport(Long userId, Long scanImageId) {
        // 소유권 검증(요청 유저의 이미지가 맞는지) 후 진행
        scanImageService.getScanImage(userId, scanImageId);

        AnalysisResult analysisResult = analysisResultRepository
                .findTopByScanImageIdOrderByCreatedAtDesc(scanImageId)
                .orElseThrow(() -> new AiAnalysisHandler(ErrorCode.ANALYSIS_RESULT_NOT_FOUND));

        return ReportConverter.toSingleImageReportResponse(analysisResult);
    }

    @Transactional(readOnly = true)
    public SessionReportResponse getSessionSimpleReport(Long userId, Long sessionId) {
        // 1. 세션 존재 여부 및 소유권 확인
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));
        if (!session.getUserId().equals(userId)) {
            throw new AiAnalysisHandler(ErrorCode.FORBIDDEN);
        }

        List<AnalysisResult> results =
                analysisResultRepository.findLatestSuccessBySessionId(session.getId());

        if (results.isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.ANALYSIS_RESULT_NOT_FOUND);
        }

        List<SessionReportResponse.ToothStatusData> toothStatusDataList = new ArrayList<>();
        for (AnalysisResult result : results) {
            for (AnalysisToothArea area : result.getToothAreas()) {
                // 정상 치아에도 lesionType 이 채워져 오므로 실제 병변(areaRatio>0)만 노출한다.
                if (area.getToothNumber() == null
                        || area.getAreaRatio() == null || area.getAreaRatio() <= 0.0) {
                    continue;
                }
                toothStatusDataList.add(SessionReportResponse.ToothStatusData.builder()
                        .toothNumber(area.getToothNumber())
                        .lesionType(area.getLesionType().name())
                        .areaRatio(area.getAreaRatio() != null ? area.getAreaRatio().floatValue() : 0.0f)
                        .riskLevel(area.getRiskLevel() != null ? area.getRiskLevel().name() : null)
                        .build());
            }
        }

        // 종합 점수 = 구역별 zoneScore 평균(무효 구역 제외). 없으면 0.
        int totalScore = (int) Math.round(results.stream()
                .map(AnalysisResult::getZoneScore)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0));

        return SessionReportResponse.builder()
                .sessionId(sessionId)
                .totalScore(totalScore)
                .summary(SessionReportResponse.ReportSummary.builder()
                        .totalPlaqueRatio(avgRatio(results, LesionType.PLAQUE))
                        .totalCalculusRatio(avgRatio(results, LesionType.CALCULUS))
                        .build())
                .toothStatuses(toothStatusDataList)
                .build();
    }

    /**
     * FastAPI report.summary 를 그대로 영속화한 {@code AnalysisResult.totalXxxRatio} 의
     * 구역 평균(값이 있는 구역만). 병변 타입별로 필드가 나뉘어 있어 분기한다.
     */
    private float avgRatio(List<AnalysisResult> results, LesionType lesionType) {
        double avg = results.stream()
                .map(r -> lesionType == LesionType.PLAQUE
                        ? r.getTotalPlaqueRatio()
                        : r.getTotalCalculusRatio())
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);
        return Math.round(avg * 10) / 10.0f;
    }
}
