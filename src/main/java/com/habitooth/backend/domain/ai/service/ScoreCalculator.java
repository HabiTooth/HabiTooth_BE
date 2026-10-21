package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.type.ToothDetectionStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 치아 → 구역 → 세션 3단계 점수 산식을 한곳에 모은 유틸.

 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScoreCalculator {

    public static final String SCORE_VERSION = "v2.3";

    /** toothScore 감점 계수. 실데이터로 재튜닝 예정인 임시값. */
    private static final double DAMAGE_K = 3.0;

    /** 구역 점수를 신뢰하려면 채점 대상 치아가 최소 이 개수는 있어야 한다. */
    private static final int MIN_VALID_TEETH = 2;   // FastAPI ZONE_MIN_TOOTH_COUNT 와 동일. 한쪽을 바꾸면 다른 쪽도.
    private static final double MIN_COVERAGE_RATIO = 0.6;

    /**
     * 치아 점수 = {@code max(0, 100 - DAMAGE_K × areaRatio)}.

     */
    public static double toothScore(Double areaRatio) {
        if (areaRatio == null) {
            return 100.0;
        }
        return Math.max(0.0, 100.0 - DAMAGE_K * areaRatio);
    }

    /**
     * 구역 점수 = 검출(DETECTED)된 치아 toothScore 의 <b>단순 평균</b>.

     */
    public static Double zoneScore(List<ToothStatusResult> toothStatuses) {
        if (toothStatuses == null || toothStatuses.isEmpty()) {
            return null;
        }

        List<ToothStatusResult> detected = toothStatuses.stream()
                .filter(ScoreCalculator::isScorable)
                .toList();
        double coverage = (double) detected.size() / toothStatuses.size();
        if (detected.size() < MIN_VALID_TEETH || coverage < MIN_COVERAGE_RATIO) {
            return null;
        }

        double avg = detected.stream()
                .mapToDouble(t -> toothScore(t.getAreaRatio()))
                .average()
                .orElse(0.0);

        return round1(avg);
    }

    /** 채점 대상 치아인지. status 가 없는(구버전) 행은 전부 검출된 치아다. */
    public static boolean isScorable(ToothStatusResult tooth) {
        return tooth != null
                && (tooth.getStatus() == null || tooth.getStatus() == ToothDetectionStatus.DETECTED);
    }

    /**
     * 병변 심각도 가중치 — 같은 areaRatio 라도 치석이 치태보다 무겁게 감점된다.

     */
    public static final double CALCULUS_SEVERITY_WEIGHT = 1.0;
    public static final double PLAQUE_SEVERITY_WEIGHT = 0.6;

    /**
     * 한 구역의 치석 점수·치태 점수를 하나로 합친다.

     */
    public static Double combineZoneScore(Double calculusZoneScore, Double plaqueZoneScore) {
        if (calculusZoneScore == null && plaqueZoneScore == null) {
            return null;
        }

        double damage = 0.0;
        if (calculusZoneScore != null) {
            damage += CALCULUS_SEVERITY_WEIGHT * (100.0 - calculusZoneScore);
        }
        if (plaqueZoneScore != null) {
            damage += PLAQUE_SEVERITY_WEIGHT * (100.0 - plaqueZoneScore);
        }

        return round1(Math.max(0.0, 100.0 - damage));
    }

    /**
     * 구역별 (병변 타입 → zoneScore) 를 {@link #combineZoneScore} 로 합쳐
     * 세션 점수 계산에 바로 넣을 수 있는 형태로 만든다.
     *
     * @return 합성 점수가 있는 구역만. 점수가 없는 구역은 키 자체가 빠진다(= 무효 구역).
     */
    public static Map<ViewType, Double> combineZoneScores(
            Map<ViewType, Map<LesionType, Double>> zoneScoresByLesion
    ) {
        Map<ViewType, Double> combined = new LinkedHashMap<>();
        if (zoneScoresByLesion == null) {
            return combined;
        }

        zoneScoresByLesion.forEach((zone, byLesion) -> {
            Double score = combineZoneScore(
                    byLesion.get(LesionType.CALCULUS),
                    byLesion.get(LesionType.PLAQUE)
            );
            if (score != null) {
                combined.put(zone, score);
            }
        });

        return combined;
    }

    /**
     * 저장된 분석 결과들을 구역 단위로 합친다.

     */
    public static Map<ViewType, Double> combineZoneScores(List<AnalysisResult> results) {
        return combineZoneScores(zoneScoresByLesion(results));
    }

    /**
     * 저장된 분석 결과들을 구역 → (병변 타입 → zoneScore) 로 묶는다.
     * 구역 리포트처럼 치석 점수·치태 점수를 따로 보여줘야 할 때 쓴다.
     */
    public static Map<ViewType, Map<LesionType, Double>> zoneScoresByLesion(List<AnalysisResult> results) {
        Map<ViewType, Map<LesionType, Double>> byZone = new LinkedHashMap<>();
        if (results == null) {
            return byZone;
        }

        for (AnalysisResult result : results) {
            if (result.getZoneScore() == null || result.getViewType() == null) {
                continue;
            }
            byZone.computeIfAbsent(result.getViewType(), k -> new EnumMap<>(LesionType.class))
                    .merge(measuredLesionType(result), result.getZoneScore(), Math::min);
        }

        return byZone;
    }

    /**
     * 저장된 분석 결과들로 세션 점수(구역 단순 평균)를 낸다.
     
     * @return 유효 구역이 하나도 없으면 null
     */
    public static Double sessionScore(List<AnalysisResult> results) {
        return sessionScore(combineZoneScores(results));
    }

   
    public static int sessionScoreOrZero(List<AnalysisResult> results) {
        Double score = sessionScore(results);
        return score == null ? 0 : (int) Math.round(score);
    }

    /** 응답 직전 반올림. null(무효 구역 등)은 그대로 null. */
    public static Integer roundScore(Double score) {
        return score == null ? null : (int) Math.round(score);
    }

    /** 이미지의 광원 → 그 이미지가 측정한 병변 타입. 광원 정보가 없으면 기존 동작대로 치석. */
    public static LesionType measuredLesionType(AnalysisResult result) {
        ScanImage scanImage = result.getScanImage();
        LightType lightType = scanImage == null ? null : scanImage.getLightType();
        return lightType == LightType.UV_LIGHT ? LesionType.PLAQUE : LesionType.CALCULUS;
    }

    /**
     * 세션 점수 = 촬영한 구역들의 zoneScore 를 <b>단순 평균</b> 한 값.
     * @param zoneScores viewType → zoneScore. null 인 무효 구역은 넣지 말 것.
     * @return 유효 구역이 하나도 없으면 null
     */
    public static Double sessionScore(Map<ViewType, Double> zoneScores) {
        if (zoneScores == null || zoneScores.isEmpty()) {
            return null;
        }

        double sum = 0.0;
        int count = 0;
        for (Double zoneScore : zoneScores.values()) {
            if (zoneScore == null) {
                continue;
            }
            sum += zoneScore;
            count++;
        }

        if (count == 0) {
            return null;
        }
        return round1(sum / count);
    }

    /** 점수·점수 차이의 공통 반올림(소수 1자리). 조회 API 가 scoreDiff 를 만들 때도 이걸 쓴다. */
    public static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    // ------------------------------------------------------------------
    // 위험 단계(RiskLevel) 임계값 — 치아(areaRatio)·점수 두 축을 같은 식에서 도출한다.
    // ------------------------------------------------------------------

    /**
     * areaRatio(%) → RiskLevel 임계값(이상). FastAPI 의 {@code RISK_*_THRESHOLD} 와 동일하게 맞췄으니
     * 한쪽을 바꾸면 반드시 다른 쪽도 함께 바꿀 것.
     */
    public static final double RISK_LOW_AREA_RATIO = 2.0;
    public static final double RISK_MEDIUM_AREA_RATIO = 5.0;
    public static final double RISK_HIGH_AREA_RATIO = 10.0;
    public static final double RISK_CRITICAL_AREA_RATIO = 20.0;

    /**
     * 점수(0~100) → RiskLevel 임계값(초과).
     */
    public static final double RISK_VERY_LOW_SCORE_ABOVE = 100.0 - DAMAGE_K * RISK_LOW_AREA_RATIO;    // 94
    public static final double RISK_LOW_SCORE_ABOVE = 100.0 - DAMAGE_K * RISK_MEDIUM_AREA_RATIO;      // 85
    public static final double RISK_MEDIUM_SCORE_ABOVE = 100.0 - DAMAGE_K * RISK_HIGH_AREA_RATIO;     // 70
    public static final double RISK_HIGH_SCORE_ABOVE = 100.0 - DAMAGE_K * RISK_CRITICAL_AREA_RATIO;   // 40

    /** 치아 병변 면적비(%) → 위험 단계. */
    public static RiskLevel riskLevelOfAreaRatio(double areaRatio) {
        if (areaRatio >= RISK_CRITICAL_AREA_RATIO) {
            return RiskLevel.CRITICAL;
        }
        if (areaRatio >= RISK_HIGH_AREA_RATIO) {
            return RiskLevel.HIGH;
        }
        if (areaRatio >= RISK_MEDIUM_AREA_RATIO) {
            return RiskLevel.MEDIUM;
        }
        if (areaRatio >= RISK_LOW_AREA_RATIO) {
            return RiskLevel.LOW;
        }
        return RiskLevel.VERY_LOW;
    }

    /** 점수(0~100, 높을수록 좋음) → 위험 단계. {@link #riskLevelOfAreaRatio} 와 경계가 일치한다. */
    public static RiskLevel riskLevelOfScore(double score) {
        if (score > RISK_VERY_LOW_SCORE_ABOVE) {
            return RiskLevel.VERY_LOW;
        }
        if (score > RISK_LOW_SCORE_ABOVE) {
            return RiskLevel.LOW;
        }
        if (score > RISK_MEDIUM_SCORE_ABOVE) {
            return RiskLevel.MEDIUM;
        }
        if (score > RISK_HIGH_SCORE_ABOVE) {
            return RiskLevel.HIGH;
        }
        return RiskLevel.CRITICAL;
    }
}
