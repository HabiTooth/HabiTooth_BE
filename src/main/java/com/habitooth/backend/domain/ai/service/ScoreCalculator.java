package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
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

    /**
     * 점수 산식 버전. DAMAGE_K 등을 바꿔 과거 점수와 구분해야 할 때 올린다.
     *
     * <p>v2.2: 한 구역을 백색광(치석)·UV(치태)로 나눠 찍는 촬영이 실제로 동작하기 시작하면서
     * 구역 점수 합성 규칙({@link #combineZoneScore})이 추가됐다. 치아/구역 점수 산식 자체는
     * v2.1 과 동일하므로 이미지 1장 단위 zoneScore 는 버전 간 그대로 비교해도 된다.
     */
    public static final String SCORE_VERSION = "v2.2";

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
     * 병변 심각도 가중치 — 같은 areaRatio 라도 치석이 치태보다 무겁게 감점된다.
     *
     * <p>치태는 칫솔질로 제거되는 가역적 단계지만, 치석은 이미 석회화돼 스케일링 없이는
     * 사라지지 않고 치주질환으로 진행하는 단계다. 그래서 치석 감점은 100%, 치태 감점은
     * 60% 만 반영한다. 실데이터가 쌓이면 재튜닝할 임시값이며, 바꿀 때는
     * {@link #SCORE_VERSION} 도 함께 올릴 것.
     */
    public static final double CALCULUS_SEVERITY_WEIGHT = 1.0;
    public static final double PLAQUE_SEVERITY_WEIGHT = 0.6;

    /**
     * 한 구역의 치석 점수·치태 점수를 하나로 합친다.
     *
     * <p>같은 구역을 백색광(치석 모델)과 UV(형광 치태)로 각각 찍으면 이미지가 2장 생기고
     * 구역 점수도 2개 나온다. 예전엔 나중에 처리된 쪽이 앞쪽을 덮어써서 한쪽 광원의 결과가
     * 통째로 사라졌다.
     *
     * <p>산식은 <b>점수 평균이 아니라 감점 합산</b>이다:
     * {@code 100 - (1.0 × 치석감점 + 0.6 × 치태감점)}.
     * 평균을 내면 "치석은 깨끗한데 치태가 심한" 구역이 중간 점수로 희석돼 버리는 반면,
     * 감점을 더하면 두 병변이 함께 있는 구역이 제대로 더 나쁘게 나온다.
     * 한쪽 광원만 찍은 구역은 그 광원의 감점만 반영된다 — 측정하지 않은 병변을
     * 있다고도, 없다고도 가정하지 않는다.
     *
     * @return 두 점수가 모두 null(= 유효 구역 점수 없음)이면 null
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
     *
     * <p>세션 점수를 다시 계산하는 조회 API(리포트/대시보드/히스토리)가 분석 시점
     * ({@code AiAnalysisService.analyzeSession})과 같은 값을 내도록 하려면 반드시 이 메서드를
     * 거쳐야 한다. 결과 행 하나는 이미지 1장(= 구역 1개 × 광원 1개)이라, 구역별로
     * 그냥 평균 내거나 Map 에 덮어쓰면 치석/치태 중 한쪽이 유실된다.
     *
     * <p>병변 타입은 촬영 광원으로 판별한다(UV=치태, 그 외=치석) — 분석 파이프라인이
     * 광원에 따라 갈리므로 이게 정본이다. 같은 구역·같은 광원 행이 여러 개면(재분석 등)
     * 더 나쁜 점수를 취한다.
     */
    public static Map<ViewType, Double> combineZoneScores(List<AnalysisResult> results) {
        Map<ViewType, Map<LesionType, Double>> byZone = new LinkedHashMap<>();
        if (results == null) {
            return Map.of();
        }

        for (AnalysisResult result : results) {
            if (result.getZoneScore() == null || result.getViewType() == null) {
                continue;
            }
            byZone.computeIfAbsent(result.getViewType(), k -> new EnumMap<>(LesionType.class))
                    .merge(measuredLesionType(result), result.getZoneScore(), Math::min);
        }

        return combineZoneScores(byZone);
    }

    /** 이미지의 광원 → 그 이미지가 측정한 병변 타입. 광원 정보가 없으면 기존 동작대로 치석. */
    private static LesionType measuredLesionType(AnalysisResult result) {
        ScanImage scanImage = result.getScanImage();
        LightType lightType = scanImage == null ? null : scanImage.getLightType();
        return lightType == LightType.UV_LIGHT ? LesionType.PLAQUE : LesionType.CALCULUS;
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
