package com.habitooth.backend.domain.dashboard.dto.response;

import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

/**
 * 홈 위험도 카드 1장(치석 / 치태). 메인 숫자는 {@code score} 이고 종합 점수와 같은 척도(0~100, 높을수록 좋음)다.
 * {@code riskLevel} 은 치아별 등급의 최댓값이 아니라 {@code score} 의 구간으로 정한다
 * ({@code ScoreCalculator.riskLevelOfScore}). {@code affectedTeeth}/{@code detectedTeeth} 는
 * "치석 검출 치아 4/16개" 같은 근거 표기용 보조 필드다.
 */
@Getter
@Builder
public class RiskCategorySummary {

    @Schema(description = "병변 종류. CALCULUS=백색광 분석, PLAQUE=UV 분석", example = "CALCULUS")
    private LesionType lesionType;

    @Schema(description = "광원별 점수(0~100, 정수). 해당 광원으로 분석된 구역 점수의 단순 평균. 종합 점수와 같은 척도",
            example = "94")
    private Integer score;

    @Schema(description = "score 구간으로 도출한 위험 단계 (94 초과 VERY_LOW, 85 초과 LOW, 70 초과 MEDIUM, 40 초과 HIGH, 그 외 CRITICAL)",
            example = "LOW")
    private RiskLevel riskLevel;

    @Schema(description = "위험 단계가 LOW 이상인 치아 수 (해당 광원 기준)", example = "1")
    private int affectedTeeth;

    @Schema(description = "해당 광원에서 검출(DETECTED)된 치아 수", example = "16")
    private int detectedTeeth;

    /**
     * @deprecated {@code affectedTeeth} / {@code detectedTeeth} 로 대체. 프론트 전환 후 다음 버전에서 제거.
     *             값은 {@code round(affectedTeeth × 100 / detectedTeeth)} 다.
     */
    @Deprecated
    @Schema(description = "[deprecated] affectedTeeth/detectedTeeth 비율(0~100). 다음 버전에서 제거", example = "6",
            deprecated = true)
    private int affectedRatio;
}
