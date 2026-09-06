package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.ViewType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("ScoreCalculator - 구역 점수 합성")
class ScoreCalculatorTest {

    @Nested
    @DisplayName("combineZoneScore")
    class CombineZoneScore {

        @Test
        @DisplayName("백색광만 찍은 구역은 치석 점수가 그대로 구역 점수가 된다")
        void calculusOnly() {
            assertThat(ScoreCalculator.combineZoneScore(70.0, null)).isEqualTo(70.0);
        }

        @Test
        @DisplayName("UV만 찍은 구역은 치태 감점이 가중치만큼만 반영된다")
        void plaqueOnly() {
            // 감점 30 × 0.6 = 18 → 82
            assertThat(ScoreCalculator.combineZoneScore(null, 70.0)).isEqualTo(82.0);
        }

        @Test
        @DisplayName("같은 감점이라도 치석 쪽이 더 크게 깎인다")
        void calculusIsHeavierThanPlaque() {
            Double calculusOnly = ScoreCalculator.combineZoneScore(60.0, null);
            Double plaqueOnly = ScoreCalculator.combineZoneScore(null, 60.0);

            assertThat(calculusOnly).isLessThan(plaqueOnly);
        }

        @Test
        @DisplayName("둘 다 찍은 구역은 감점이 합산돼 어느 한쪽보다 나쁜 점수가 된다")
        void bothLesionsAccumulate() {
            // 치석 감점 20 × 1.0 + 치태 감점 40 × 0.6 = 44 → 56
            Double combined = ScoreCalculator.combineZoneScore(80.0, 60.0);

            assertThat(combined).isEqualTo(56.0);
            assertThat(combined).isLessThan(80.0);
            assertThat(combined).isLessThan(60.0);
        }

        @Test
        @DisplayName("감점 합이 100을 넘어도 0 아래로는 내려가지 않는다")
        void clampedAtZero() {
            assertThat(ScoreCalculator.combineZoneScore(0.0, 0.0)).isEqualTo(0.0);
        }

        @Test
        @DisplayName("두 점수가 모두 없으면 무효 구역(null)")
        void bothMissing() {
            assertThat(ScoreCalculator.combineZoneScore(null, null)).isNull();
        }
    }

    @Nested
    @DisplayName("combineZoneScores + sessionScore")
    class CombineZoneScores {

        @Test
        @DisplayName("구역별로 치석/치태 점수를 합쳐 세션 점수 입력을 만든다")
        void combinesPerZone() {
            Map<ViewType, Map<LesionType, Double>> byZone = new LinkedHashMap<>();
            byZone.put(ViewType.LOWER_FRONT, byLesion(80.0, 60.0));
            byZone.put(ViewType.UPPER_FRONT, byLesion(90.0, null));

            Map<ViewType, Double> combined = ScoreCalculator.combineZoneScores(byZone);

            assertThat(combined)
                    .containsEntry(ViewType.LOWER_FRONT, 56.0)
                    .containsEntry(ViewType.UPPER_FRONT, 90.0);
        }

        @Test
        @DisplayName("한 광원만 유효해도 그 구역은 세션 점수에 포함된다")
        void zoneStaysValidWithOneLight() {
            Map<ViewType, Map<LesionType, Double>> byZone = new LinkedHashMap<>();
            byZone.put(ViewType.LOWER_FRONT, byLesion(null, 70.0));

            Map<ViewType, Double> combined = ScoreCalculator.combineZoneScores(byZone);

            assertThat(combined).containsOnlyKeys(ViewType.LOWER_FRONT);
            assertThat(ScoreCalculator.sessionScore(combined)).isEqualTo(82.0);
        }

        @Test
        @DisplayName("치태만 있는 구역과 치석만 있는 구역이 섞여도 구역 가중 평균이 유지된다")
        void mixedZonesAreWeightAveraged() {
            Map<ViewType, Map<LesionType, Double>> byZone = new LinkedHashMap<>();
            byZone.put(ViewType.LOWER_FRONT, byLesion(80.0, null));   // 가중치 0.100
            byZone.put(ViewType.OUTER_CENTER, byLesion(null, 50.0));  // 가중치 0.130 → 70.0

            Double sessionScore = ScoreCalculator.sessionScore(
                    ScoreCalculator.combineZoneScores(byZone));

            double expected = (0.100 * 80.0 + 0.130 * 70.0) / (0.100 + 0.130);
            assertThat(sessionScore).isCloseTo(expected, within(0.05));
        }

        private Map<LesionType, Double> byLesion(Double calculus, Double plaque) {
            Map<LesionType, Double> byLesion = new EnumMap<>(LesionType.class);
            if (calculus != null) {
                byLesion.put(LesionType.CALCULUS, calculus);
            }
            if (plaque != null) {
                byLesion.put(LesionType.PLAQUE, plaque);
            }
            return byLesion;
        }
    }
}
