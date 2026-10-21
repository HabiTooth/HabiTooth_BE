package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.common.type.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ScoreCalculator - 위험 단계 임계값 (areaRatio ↔ 점수 경계 일치)")
class ScoreCalculatorRiskLevelTest {

    @ParameterizedTest(name = "areaRatio {0}% → {1}")
    @CsvSource({
            "0.0, VERY_LOW",
            "1.9, VERY_LOW",
            "2.0, LOW",
            "4.9, LOW",
            "5.0, MEDIUM",
            "9.9, MEDIUM",
            "10.0, HIGH",
            "19.9, HIGH",
            "20.0, CRITICAL",
            "35.0, CRITICAL",
    })
    void riskLevelOfAreaRatio(double areaRatio, RiskLevel expected) {
        assertThat(ScoreCalculator.riskLevelOfAreaRatio(areaRatio)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "score {0} → {1}")
    @CsvSource({
            "100.0, VERY_LOW",
            "94.1, VERY_LOW",
            "94.0, LOW",
            "85.1, LOW",
            "85.0, MEDIUM",
            "70.1, MEDIUM",
            "70.0, HIGH",
            "40.1, HIGH",
            "40.0, CRITICAL",
            "0.0, CRITICAL",
    })
    void riskLevelOfScore(double score, RiskLevel expected) {
        assertThat(ScoreCalculator.riskLevelOfScore(score)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "areaRatio {0}% 치아의 toothScore 로 매긴 등급 = areaRatio 로 매긴 등급")
    @CsvSource({"0.0", "1.99", "2.0", "4.99", "5.0", "9.99", "10.0", "19.99", "20.0", "33.3"})
    void scoreAndAreaRatioBoundariesAgree(double areaRatio) {
        double toothScore = ScoreCalculator.toothScore(areaRatio);

        assertThat(ScoreCalculator.riskLevelOfScore(toothScore))
                .isEqualTo(ScoreCalculator.riskLevelOfAreaRatio(areaRatio));
    }
}
