package com.habitooth.backend.domain.history.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.service.ScoreCalculator;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.history.dto.HistoryPeriodFilter;
import com.habitooth.backend.domain.history.dto.HistoryScoreFilter;
import com.habitooth.backend.domain.history.dto.response.HistoryListItem;
import com.habitooth.backend.domain.history.dto.response.HistoryListResponse;
import com.habitooth.backend.domain.history.dto.response.HistoryRecordItem;
import com.habitooth.backend.domain.history.dto.response.HistoryScoreTrendItem;
import com.habitooth.backend.domain.history.dto.response.HistoryTodayResponse;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HistoryService {

    private final ScanSessionRepository scanSessionRepository;
    private final AnalysisResultRepository analysisResultRepository;

    public HistoryTodayResponse getToday(Long userId) {
        List<ScanSession> recentTwo = scanSessionRepository
                .findTop2ByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        if (recentTwo.isEmpty()) {
            return null;
        }

        ScanSession current = recentTwo.get(0);
        List<AnalysisResult> currentResults = getAnalysisResults(current.getId());
        int currentScore = calcAvgScore(currentResults);
        RiskLevel riskLevel = calcMaxRiskLevel(currentResults);

        Integer scoreDiff = null;
        if (recentTwo.size() == 2) {
            int previousScore = calcAvgScore(getAnalysisResults(recentTwo.get(1).getId()));
            scoreDiff = currentScore - previousScore;
        }

        return HistoryTodayResponse.builder()
                .sessionId(current.getId())
                .date(current.getStartedAt().toLocalDate())
                .time(current.getStartedAt().toLocalTime())
                .score(currentScore)
                .riskLevel(riskLevel)
                .scoreDiff(scoreDiff)
                .build();
    }

    public List<HistoryScoreTrendItem> getScoreTrend(Long userId) {
        List<ScanSession> recent4 = scanSessionRepository
                .findTop4ByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        List<HistoryScoreTrendItem> items = new ArrayList<>();
        for (ScanSession session : recent4) {
            int score = calcAvgScore(getAnalysisResults(session.getId()));
            items.add(HistoryScoreTrendItem.builder()
                    .sessionId(session.getId())
                    .date(session.getStartedAt().toLocalDate())
                    .score(score)
                    .build());
        }

        // 최신순 → 시간순 역정렬
        Collections.reverse(items);
        return items;
    }

    public List<HistoryRecordItem> getRecords(Long userId) {
        List<ScanSession> recent4 = scanSessionRepository
                .findTop4ByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        List<HistoryRecordItem> items = new ArrayList<>();
        for (ScanSession session : recent4) {
            List<AnalysisResult> results = getAnalysisResults(session.getId());
            items.add(HistoryRecordItem.builder()
                    .sessionId(session.getId())
                    .date(session.getStartedAt().toLocalDate())
                    .time(session.getStartedAt().toLocalTime())
                    .score(calcAvgScore(results))
                    .riskLevel(calcMaxRiskLevel(results))
                    .build());
        }

        return items;
    }

    public HistoryListResponse getList(Long userId, HistoryPeriodFilter period, HistoryScoreFilter scoreFilter, int page, int size) {
        LocalDateTime since = period.toSince(LocalDateTime.now());
        List<ScanSession> sessions = scanSessionRepository
                .findAllByUserIdAndStatusAndPeriod(userId, ScanSessionStatus.COMPLETED, since);

        List<HistoryListItem> filtered = new ArrayList<>();
        for (ScanSession session : sessions) {
            List<AnalysisResult> results = getAnalysisResults(session.getId());
            int score = calcAvgScore(results);
            if (!scoreFilter.matches(score)) continue;

            filtered.add(HistoryListItem.builder()
                    .sessionId(session.getId())
                    .date(session.getStartedAt().toLocalDate())
                    .score(score)
                    .plaqueRiskLevel(calcRiskLevel(results, LesionType.PLAQUE))
                    .calculusRiskLevel(calcRiskLevel(results, LesionType.CALCULUS))
                    .build());
        }

        int totalCount = filtered.size();
        int totalPages = (int) Math.ceil(totalCount / (double) size);
        int fromIndex = Math.min(page * size, totalCount);
        int toIndex = Math.min(fromIndex + size, totalCount);

        return HistoryListResponse.builder()
                .totalCount(totalCount)
                .page(page)
                .size(size)
                .totalPages(totalPages)
                .items(filtered.subList(fromIndex, toIndex))
                .build();
    }

    private List<AnalysisResult> getAnalysisResults(Long sessionId) {
        // 구역별 최신 SUCCESS 1건씩. 재분석 누적/실패 행 제외.
        return analysisResultRepository.findLatestSuccessBySessionId(sessionId);
    }

    private int calcAvgScore(List<AnalysisResult> results) {
        // totalScore(@Deprecated) → zoneScore. null(무효 구역)은 평균에서 제외.
        // 구역별 치석/치태 점수를 합친 뒤 평균 — 두 광원으로 찍은 구역의 중복 집계 방지.
        return (int) Math.round(
                ScoreCalculator.combineZoneScores(results).values().stream()
                        .mapToDouble(Double::doubleValue)
                        .average()
                        .orElse(0.0));
    }

    private RiskLevel calcMaxRiskLevel(List<AnalysisResult> results) {
        return results.stream()
                .flatMap(r -> r.getToothAreas().stream())
                .map(AnalysisToothArea::getRiskLevel)
                .filter(riskLevel -> riskLevel != null)
                .max((a, b) -> Integer.compare(a.ordinal(), b.ordinal()))
                .orElse(RiskLevel.VERY_LOW);
    }

    private RiskLevel calcRiskLevel(
            List<AnalysisResult> results,
            LesionType lesionType
    ) {
        return results.stream()
                .flatMap(r -> r.getToothAreas().stream())
                .filter(area -> area.getLesionType() == lesionType)
                .map(AnalysisToothArea::getRiskLevel)
                .filter(riskLevel -> riskLevel != null)
                .max((a, b) -> Integer.compare(a.ordinal(), b.ordinal()))
                .orElse(RiskLevel.VERY_LOW);
    }
}
