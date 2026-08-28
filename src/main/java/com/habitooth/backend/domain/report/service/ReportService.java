package com.habitooth.backend.domain.report.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.ToothStatus;
import com.habitooth.backend.domain.ai.repository.AnalysisDetectedIssueRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.repository.ToothStatusRepository;
import com.habitooth.backend.domain.ai.service.ToothAggregationService;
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

    @Transactional
    public SessionReportResponse getSessionSimpleReport(Long userId, Long sessionId) {
        // 1. 세션 존재 여부 및 소유권 확인
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));
        if (!session.getUserId().equals(userId)) {
            throw new AiAnalysisHandler(ErrorCode.FORBIDDEN);
        }

        // 2. 이미 집계 완료된 치아 상태(tooth_status)가 존재하는지 확인
        List<ToothStatus> toothStatuses = toothStatusRepository.findAllBySessionId(sessionId);

        // 분석은 끝났으나 집계 테이블(tooth_status)이 비어있다면 실시간 정제 후 보존
        if (toothStatuses.isEmpty()) {
            toothStatuses = toothAggregationService.aggregate(sessionId);
        }

        // 4. 통계 정보 계산 (전체 치아 대비 종합 치태/치석 면적의 평균값 산출)
        float totalPlaqueRatio = 0.0f;
        float totalCalculusRatio = 0.0f;
        int plaqueCount = 0;
        int calculusCount = 0;

        List<SessionReportResponse.ToothStatusData> toothStatusDataList = new ArrayList<>();

        for (ToothStatus status : toothStatuses) {
            // 통계용 누적 연산
            if (status.getPlaqueRatio() > 0) {
                totalPlaqueRatio += status.getPlaqueRatio();
                plaqueCount++;
            }
            if (status.getCalculusRatio() > 0) {
                totalCalculusRatio += status.getCalculusRatio();
                calculusCount++;
            }

            // 주로 노출할 메인 병변 종류 선택 (치석 우선순위)
            String primaryLesion = status.getCalculusRatio() >= status.getPlaqueRatio() ? "CALCULUS" : "PLAQUE";
            float maxRatio = (float) Math.max(status.getCalculusRatio(), status.getPlaqueRatio());

            toothStatusDataList.add(SessionReportResponse.ToothStatusData.builder()
                    .toothNumber(status.getToothNumber())
                    .lesionType(primaryLesion)
                    .areaRatio(maxRatio)
                    .riskLevel(status.getRiskLevel().name()) // HEALTHY, WARNING, DANGER ENUM 명칭
                    .build());
        }

        //평균값 도출
        float avgPlaque = plaqueCount > 0 ? (totalPlaqueRatio / plaqueCount) : 0.0f;
        float avgCalculus = calculusCount > 0 ? (totalCalculusRatio / calculusCount) : 0.0f;

        // 2차 ERD의 점수 계산 로직 준용 (치아 상태별 차감 방식 혹은 세션 가중치 반영)
        // 예시: 100점에서 시작하여 문제가 있는 치아 개수당 감점
        int dangerCount = (int) toothStatuses.stream().filter(s -> "DANGER".equals(s.getRiskLevel().name())).count();
        int warningCount = (int) toothStatuses.stream().filter(s -> "WARNING".equals(s.getRiskLevel().name())).count();
        int finalScore = Math.max(50, 100 - (dangerCount * 10 + warningCount * 4));

        return SessionReportResponse.builder()
                .sessionId(sessionId)
                .totalScore(finalScore)
                .summary(SessionReportResponse.ReportSummary.builder()
                        .totalPlaqueRatio(Math.round(avgPlaque * 10) / 10.0f) // 소수점 첫째자리 정돈
                        .totalCalculusRatio(Math.round(avgCalculus * 10) / 10.0f)
                        .build())
                .toothStatuses(toothStatusDataList)
                .build();
    }


}