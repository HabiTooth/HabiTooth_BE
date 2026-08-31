package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.common.type.ViewType;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 치아 → 구역 → 세션 3단계 점수 산식을 한곳에 모은 유틸.
 *
 * <p>FastAPI 는 치아별 {@code areaRatio}/{@code riskLevel} 만 주고 점수는 주지 않으므로
 * Spring 이 아래 산식으로 합성한다. 여러 서비스에서 같은 산식이 필요해 정적 유틸로 뺐다.
 * (oralHealthScore / 노후화 감쇠 / 주간 점수까지 붙으면 @Component ScoreService 로 승격할 것)
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScoreCalculator {

    /** 점수 산식 버전. DAMAGE_K 등을 바꿔 과거 점수와 구분해야 할 때 올린다. */
    public static final String SCORE_VERSION = "v2.1";

    /** toothScore 감점 계수. 실데이터로 재튜닝 예정인 임시값. */
    private static final double DAMAGE_K = 3.0;

    /** 구역 점수를 신뢰하려면 채점 대상 치아가 최소 이 개수는 있어야 한다. */
    private static final int MIN_VALID_TEETH = 3;

    /** 구역 점수 합성 가중: 평균 70% + 최저 30% (한 치아만 나빠도 끌어내리도록). */
    private static final double ZONE_AVG_WEIGHT = 0.7;
    private static final double ZONE_MIN_WEIGHT = 0.3;

    /**
     * 세션 점수용 구역 가중치. 합계 1.00.
     *
     * <p>⚠️ 13구역 분할에 맞춰 재산정한 <b>임시값</b>이다. 기존 9구역 가중치의 악궁별 합
     * (상악 설측 0.29 / 하악 설측 0.36 / 외측 0.35)을 유지하면서, 설측을 5구역으로
     * 쪼갤 때 전치부에 약간 더, 대구치/소구치는 균등 배분했다.
     * 점수체계 문서(§6)에 13구역 확정 가중치가 나오면 그 값으로 교체할 것.
     */
    public static final Map<ViewType, Double> ZONE_WEIGHTS = Map.ofEntries(
            // 상악 설측 (합 0.29)
            Map.entry(ViewType.UPPER_RIGHT_MOLAR, 0.055),
            Map.entry(ViewType.UPPER_RIGHT_PREMOLAR, 0.055),
            Map.entry(ViewType.UPPER_FRONT, 0.070),
            Map.entry(ViewType.UPPER_LEFT_PREMOLAR, 0.055),
            Map.entry(ViewType.UPPER_LEFT_MOLAR, 0.055),
            // 하악 설측 (합 0.36) — 치석 호발 부위라 기존에도 가중이 높았다
            Map.entry(ViewType.LOWER_RIGHT_MOLAR, 0.065),
            Map.entry(ViewType.LOWER_RIGHT_PREMOLAR, 0.065),
            Map.entry(ViewType.LOWER_FRONT, 0.100),
            Map.entry(ViewType.LOWER_LEFT_PREMOLAR, 0.065),
            Map.entry(ViewType.LOWER_LEFT_MOLAR, 0.065),
            // 외측 (합 0.35) — 기존값 유지
            Map.entry(ViewType.OUTER_RIGHT, 0.11),
            Map.entry(ViewType.OUTER_CENTER, 0.13),
            Map.entry(ViewType.OUTER_LEFT, 0.11)
    );

    /**
     * 치아 점수 = {@code max(0, 100 - DAMAGE_K × areaRatio)}.
     * areaRatio 가 없으면(병변 없는 치아) 만점(100)으로 본다.
     */
    public static double toothScore(Double areaRatio) {
        if (areaRatio == null) {
            return 100.0;
        }
        return Math.max(0.0, 100.0 - DAMAGE_K * areaRatio);
    }

    /**
     * 구역 점수 = {@code 0.7 × 평균 toothScore + 0.3 × 최저 toothScore}.
     * 채점 대상 치아가 {@value #MIN_VALID_TEETH}개 미만이면 신뢰 불가로 보고 null.
     */
    public static Double zoneScore(List<ToothStatusResult> toothStatuses) {
        if (toothStatuses == null || toothStatuses.size() < MIN_VALID_TEETH) {
            return null;
        }

        double[] scores = toothStatuses.stream()
                .mapToDouble(t -> toothScore(t.getAreaRatio()))
                .toArray();

        double avg = Arrays.stream(scores).average().orElse(0.0);
        double min = Arrays.stream(scores).min().orElse(0.0);

        return round1(ZONE_AVG_WEIGHT * avg + ZONE_MIN_WEIGHT * min);
    }

    /**
     * 세션 점수 = 촬영한 구역들의 zoneScore 를 <b>구역 가중 평균</b> 한 값.
     *
     * <p>촬영한 구역 집합 안에서만 정규화하므로 정밀(설측 10구역)/간단(외측 3구역) 모두
     * 0~100 스케일이 된다. 다만 이 값은 "이번에 찍은 구역이 어땠는가"일 뿐 전체 구강
     * 상태가 아니므로, 프론트에는 반드시 유효 구역 수를 병기해 노출할 것.
     *
     * @param zoneScores viewType → zoneScore. null 인 무효 구역은 넣지 말 것.
     * @return 유효 구역이 하나도 없으면 null
     */
    public static Double sessionScore(Map<ViewType, Double> zoneScores) {
        if (zoneScores == null || zoneScores.isEmpty()) {
            return null;
        }

        double weightSum = 0.0;
        double weighted = 0.0;
        for (Map.Entry<ViewType, Double> entry : zoneScores.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            double w = ZONE_WEIGHTS.getOrDefault(entry.getKey(), 0.0);
            weightSum += w;
            weighted += w * entry.getValue();
        }

        if (weightSum <= 0.0) {
            return null;
        }
        return round1(weighted / weightSum);
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
