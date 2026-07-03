package com.habitooth.backend.domain.dashboard.service;

import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardReportResponse;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardRiskResponse;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardScoreResponse;
import com.habitooth.backend.domain.dashboard.dto.response.RiskCategorySummary;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private final ScanSessionRepository scanSessionRepository;
    private final ScanImageRepository scanImageRepository;
    private final AnalysisResultRepository analysisResultRepository;

    public DashboardScoreResponse getScore(Long userId) {
        List<ScanSession> recentTwo = scanSessionRepository
                .findTop2ByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        if (recentTwo.isEmpty()) {
            return DashboardScoreResponse.builder().build();
        }

        ScanSession current = recentTwo.get(0);
        int currentScore = calcAvgScore(getAnalysisResults(current.getId()));

        Integer scoreDiff = null;
        if (recentTwo.size() == 2) {
            int previousScore = calcAvgScore(getAnalysisResults(recentTwo.get(1).getId()));
            scoreDiff = currentScore - previousScore;
        }

        return DashboardScoreResponse.builder()
                .sessionId(current.getId())
                .score(currentScore)
                .scoreDiff(scoreDiff)
                .scannedAt(current.getStartedAt())
                .build();
    }

    public DashboardReportResponse getReport(Long userId) {
        Optional<ScanSession> sessionOpt = scanSessionRepository
                .findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        if (sessionOpt.isEmpty()) {
            return DashboardReportResponse.builder().build();
        }

        ScanSession session = sessionOpt.get();
        List<AnalysisResult> results = getAnalysisResults(session.getId());

        return DashboardReportResponse.builder()
                .sessionId(session.getId())
                .scannedAt(session.getStartedAt())
                .averageScore(calcAvgScore(results))
                .plaqueRiskLevel(calcMaxRiskByLesion(results, LesionType.PLAQUE))
                .calculusRiskLevel(calcMaxRiskByLesion(results, LesionType.CALCULUS))
                .build();
    }

    public DashboardRiskResponse getRisk(Long userId) {
        Optional<ScanSession> sessionOpt = scanSessionRepository
                .findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);

        if (sessionOpt.isEmpty()) {
            return DashboardRiskResponse.builder().categories(List.of()).build();
        }

        ScanSession session = sessionOpt.get();
        List<AnalysisResult> results = getAnalysisResults(session.getId());

        // 전체 감지된 치아 수 (중복 제거)
        Set<Integer> totalTeeth = results.stream()
                .flatMap(r -> r.getToothAreas().stream())
                .map(area -> area.getToothNumber())
                .filter(n -> n != null)
                .collect(Collectors.toSet());

        int totalCount = totalTeeth.isEmpty() ? 1 : totalTeeth.size();

        List<RiskCategorySummary> categories = new ArrayList<>();
        for (LesionType lesionType : LesionType.values()) {
            List<AnalysisDetectedIssue> issues = results.stream()
                    .flatMap(r -> r.getDetectedIssues().stream())
                    .filter(i -> i.getLesionType() == lesionType)
                    .toList();

            if (issues.isEmpty()) continue;

            Set<Integer> affectedTeeth = issues.stream()
                    .map(AnalysisDetectedIssue::getToothNumber)
                    .filter(n -> n != null)
                    .collect(Collectors.toSet());

            int affectedRatio = (int) Math.round(affectedTeeth.size() * 100.0 / totalCount);

            RiskLevel maxRisk = issues.stream()
                    .map(AnalysisDetectedIssue::getRiskLevel)
                    .max((a, b) -> a.ordinal() - b.ordinal())
                    .orElse(RiskLevel.VERY_LOW);

            categories.add(RiskCategorySummary.builder()
                    .lesionType(lesionType)
                    .riskLevel(maxRisk)
                    .affectedRatio(affectedRatio)
                    .build());
        }

        return DashboardRiskResponse.builder()
                .sessionId(session.getId())
                .categories(categories)
                .build();
    }

    private List<AnalysisResult> getAnalysisResults(Long sessionId) {
        List<Long> imageIds = scanImageRepository.findAllByScanSessionId(sessionId)
                .stream().map(ScanImage::getId).toList();
        if (imageIds.isEmpty()) return new ArrayList<>();
        return analysisResultRepository.findAllByScanImage_IdIn(imageIds);
    }

    private int calcAvgScore(List<AnalysisResult> results) {
        return (int) results.stream()
                .mapToInt(r -> r.getTotalScore() == null ? 0 : r.getTotalScore())
                .average()
                .orElse(0);
    }

    private RiskLevel calcMaxRiskByLesion(List<AnalysisResult> results, LesionType lesionType) {
        return results.stream()
                .flatMap(r -> r.getDetectedIssues().stream())
                .filter(i -> i.getLesionType() == lesionType)
                .map(AnalysisDetectedIssue::getRiskLevel)
                .max((a, b) -> a.ordinal() - b.ordinal())
                .orElse(RiskLevel.VERY_LOW);
    }
}
