package com.habitooth.backend.domain.dashboard.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.service.ScoreCalculator;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardReportResponse;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardRiskResponse;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardScoreResponse;
import com.habitooth.backend.domain.dashboard.dto.response.RiskCategorySummary;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private final ScanSessionRepository scanSessionRepository;
    private final AnalysisResultRepository analysisResultRepository;

    public DashboardScoreResponse getScore(Long userId) {
        Optional<ScanSession> currentOpt = latestCompletedSession(userId);
        if (currentOpt.isEmpty()) {
            return DashboardScoreResponse.builder().build();
        }

        ScanSession current = currentOpt.get();
        int currentScore = calcAvgScore(getAnalysisResults(current.getId()));

        // 직전 세션 = 기준 세션보다 먼저 시작한 완료 세션 중 최신 1건 (LLM 리포트의 이전 세션 선택과 동일).
        Integer scoreDiff = scanSessionRepository
                .findFirstByUserIdAndStatusAndDeletedAtIsNullAndStartedAtBeforeOrderByStartedAtDesc(
                        userId, ScanSessionStatus.COMPLETED, current.getStartedAt())
                .map(previous -> currentScore - calcAvgScore(getAnalysisResults(previous.getId())))
                .orElse(null);

        return DashboardScoreResponse.builder()
                .sessionId(current.getId())
                .score(currentScore)
                .scoreDiff(scoreDiff)
                .scannedAt(current.getStartedAt())
                .build();
    }

    public DashboardReportResponse getReport(Long userId) {
        Optional<ScanSession> sessionOpt = latestCompletedSession(userId);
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

    /**
     * 홈 위험도 카드. 카테고리(치석/치태)마다 종합 점수와 같은 척도의 "광원별 점수" 하나를 내려준다.

     */
    public DashboardRiskResponse getRisk(Long userId) {
        Optional<ScanSession> sessionOpt = latestCompletedSession(userId);
        if (sessionOpt.isEmpty()) {
            return DashboardRiskResponse.builder()
                    .categories(List.of())
                    .build();
        }

        ScanSession session = sessionOpt.get();
        List<AnalysisResult> results = getAnalysisResults(session.getId());

        // 치아 행의 lesionType 라벨은 광원별로 모든 치아에 찍히므로 분류 기준으로 쓰지 않는다.
        // 결과(=이미지)의 촬영 광원으로 나눈다: 백색광 → CALCULUS, UV → PLAQUE.
        Map<LesionType, List<AnalysisResult>> resultsByLesion = results.stream()
                .collect(Collectors.groupingBy(ScoreCalculator::measuredLesionType));
        Map<ViewType, Map<LesionType, Double>> zoneScoresByLesion = ScoreCalculator.zoneScoresByLesion(results);

        List<RiskCategorySummary> categories = new ArrayList<>();
        for (LesionType lesionType : LesionType.values()) {
            List<AnalysisResult> lesionResults = resultsByLesion.getOrDefault(lesionType, List.of());
            summarize(lesionType, lesionResults, zoneScoresByLesion).ifPresent(categories::add);
        }

        return DashboardRiskResponse.builder()
                .sessionId(session.getId())
                .categories(categories)
                .build();
    }

    /** 한 광원(병변 타입)의 카드 1장. 결과가 없거나 검출 치아가 0개, 점수를 낼 구역이 없으면 empty. */
    private Optional<RiskCategorySummary> summarize(
            LesionType lesionType,
            List<AnalysisResult> lesionResults,
            Map<ViewType, Map<LesionType, Double>> zoneScoresByLesion
    ) {
        if (lesionResults.isEmpty()) {
            return Optional.empty();
        }

        List<AnalysisToothArea> detectedAreas = lesionResults.stream()
                .flatMap(r -> r.getToothAreas().stream())
                .filter(AnalysisToothArea::isDetected)
                .filter(area -> area.getToothNumber() != null)
                .toList();

        Set<Integer> detectedTeeth = detectedAreas.stream()
                .map(AnalysisToothArea::getToothNumber)
                .collect(Collectors.toSet());
        if (detectedTeeth.isEmpty()) {
            return Optional.empty();
        }

        Double score = lesionScore(lesionType, lesionResults, zoneScoresByLesion);
        if (score == null) {
            return Optional.empty();
        }

        Set<Integer> affectedTeeth = detectedAreas.stream()
                .filter(area -> isAffected(area.getRiskLevel()))
                .map(AnalysisToothArea::getToothNumber)
                .collect(Collectors.toSet());

        return Optional.of(RiskCategorySummary.builder()
                .lesionType(lesionType)
                .score(ScoreCalculator.roundScore(score))
                .riskLevel(ScoreCalculator.riskLevelOfScore(score))
                .affectedTeeth(affectedTeeth.size())
                .detectedTeeth(detectedTeeth.size())
                .affectedRatio((int) Math.round(affectedTeeth.size() * 100.0 / detectedTeeth.size()))
                .build());
    }

    /**
     * 광원별 점수 = 그 광원으로 분석된 구역 점수의 단순 평균(소수 1자리).
     * 구역 점수가 저장돼 있으면 그 값({@code zoneScoresByLesion}, 같은 구역을 여러 번 찍었으면 최저),
     * 없으면(구버전 결과) 그 구역의 DETECTED 치아 점수 평균으로 대체한다. 둘 다 없으면 구역을 제외한다.
     */
    private Double lesionScore(
            LesionType lesionType,
            List<AnalysisResult> lesionResults,
            Map<ViewType, Map<LesionType, Double>> zoneScoresByLesion
    ) {
        Map<ViewType, Double> scoreByZone = new LinkedHashMap<>();
        for (AnalysisResult result : lesionResults) {
            ViewType zone = result.getViewType();
            if (zone == null) {
                continue;
            }
            Double zoneScore = Optional.ofNullable(zoneScoresByLesion.get(zone))
                    .map(byLesion -> byLesion.get(lesionType))
                    .orElse(null);
            if (zoneScore == null) {
                zoneScore = averageDetectedToothScore(result);
            }
            if (zoneScore == null) {
                continue;
            }
            scoreByZone.merge(zone, zoneScore, Math::min);
        }
        // 세션 종합 점수와 같은 "구역 단순 평균" — 유효 구역이 없으면 null.
        return ScoreCalculator.sessionScore(scoreByZone);
    }

    private static Double averageDetectedToothScore(AnalysisResult result) {
        List<Double> toothScores = result.getToothAreas().stream()
                .filter(AnalysisToothArea::isDetected)
                .map(AnalysisToothArea::getToothScore)
                .filter(score -> score != null)
                .toList();
        if (toothScores.isEmpty()) {
            return null;
        }
        double avg = toothScores.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        return ScoreCalculator.round1(avg);
    }

    /** "영향받은 치아" = 등급 LOW 이상. areaRatio > 0 이 아니라 등급 임계값과 같은 기준을 쓴다. */
    private static boolean isAffected(RiskLevel riskLevel) {
        return riskLevel != null && riskLevel.compareTo(RiskLevel.LOW) >= 0;
    }

    /** 홈 화면의 기준 세션: 완료(COMPLETED)·미삭제 세션 중 가장 최근 시작한 1건. 점수·리포트·위험도가 모두 이걸 쓴다. */
    private Optional<ScanSession> latestCompletedSession(Long userId) {
        return scanSessionRepository
                .findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(userId, ScanSessionStatus.COMPLETED);
    }

    private List<AnalysisResult> getAnalysisResults(Long sessionId) {
        // 구역별 최신 SUCCESS 1건씩. 재분석 누적/실패 행 제외.
        return analysisResultRepository.findLatestSuccessBySessionId(sessionId);
    }

    private int calcAvgScore(List<AnalysisResult> results) {
        // 구역 단순 평균 — POST /analyze, 리포트, 히스토리와 같은 산식.
        return ScoreCalculator.sessionScoreOrZero(results);
    }

    private RiskLevel calcMaxRiskByLesion(
            List<AnalysisResult> results,
            LesionType lesionType
    ) {
        return results.stream()
                .flatMap(r -> r.getToothAreas().stream())
                .filter(area -> area.getLesionType() == lesionType)
                .map(AnalysisToothArea::getRiskLevel)
                .filter(risk -> risk != null)
                .max((a, b) -> Integer.compare(a.ordinal(), b.ordinal()))
                .orElse(RiskLevel.VERY_LOW);
    }
}
