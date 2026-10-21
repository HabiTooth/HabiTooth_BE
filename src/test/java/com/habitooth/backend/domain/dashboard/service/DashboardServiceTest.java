package com.habitooth.backend.domain.dashboard.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.service.ScoreCalculator;
import com.habitooth.backend.domain.ai.type.ToothDetectionStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardRiskResponse;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardScoreResponse;
import com.habitooth.backend.domain.dashboard.dto.response.RiskCategorySummary;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("DashboardService")
class DashboardServiceTest {

    private static final long USER_ID = 1L;
    private static final long SESSION_ID = 10L;
    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 10, 20, 16, 39);

    @Mock
    private ScanSessionRepository scanSessionRepository;
    @Mock
    private AnalysisResultRepository analysisResultRepository;

    private DashboardService dashboardService;
    private ScanSession session;

    @BeforeEach
    void setUp() {
        dashboardService = new DashboardService(scanSessionRepository, analysisResultRepository);
        session = session(SESSION_ID, STARTED_AT);

        lenient().when(scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(
                        USER_ID, ScanSessionStatus.COMPLETED))
                .thenReturn(Optional.of(session));
    }

    @Nested
    @DisplayName("getRisk - 광원별 점수·등급·검출 치아 수")
    class GetRisk {

        @Test
        @DisplayName("백색광만 찍은 세션은 CALCULUS 카테고리만 내려주고 PLAQUE 는 없다")
        void whiteLightOnly_hasOnlyCalculus() {
            AnalysisResult white = result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 91.0);
            white.addToothArea(tooth(11, 0.0));
            white.addToothArea(tooth(12, 0.0));
            white.addToothArea(tooth(13, 0.0));
            white.addToothArea(tooth(14, 3.0));   // LOW

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(white));

            DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

            assertThat(response.getSessionId()).isEqualTo(SESSION_ID);
            assertThat(response.getCategories()).extracting(RiskCategorySummary::getLesionType)
                    .containsExactly(LesionType.CALCULUS);

            RiskCategorySummary calc = category(response, LesionType.CALCULUS);
            assertThat(calc.getScore()).isEqualTo(91);
            assertThat(calc.getRiskLevel()).isEqualTo(RiskLevel.LOW);
            assertThat(calc.getAffectedTeeth()).isEqualTo(1);
            assertThat(calc.getDetectedTeeth()).isEqualTo(4);
            assertThat(calc.getAffectedRatio()).isEqualTo(25);
        }

        @Test
        @DisplayName("치아 1개만 심하면 점수가 떨어지고 affectedTeeth=1, 등급은 치아 최댓값이 아니라 점수 구간으로 정한다")
        void singleSevereTooth_scoreDropsAndAffectedIsOne() {
            // toothScore 100, 100, 25 → zoneScore 75 (FastAPI 가 계산해 준 값을 그대로 저장)
            AnalysisResult white = result(ViewType.LOWER_FRONT, LightType.WHITE_LIGHT, 75.0);
            white.addToothArea(tooth(31, 0.0));
            white.addToothArea(tooth(32, 0.0));
            white.addToothArea(tooth(33, 25.0));   // CRITICAL

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(white));

            RiskCategorySummary calc = category(dashboardService.getRisk(USER_ID), LesionType.CALCULUS);

            assertThat(calc.getScore()).isEqualTo(75);
            assertThat(calc.getRiskLevel()).isEqualTo(RiskLevel.MEDIUM);   // 75 → MEDIUM (치아는 CRITICAL)
            assertThat(calc.getAffectedTeeth()).isEqualTo(1);
            assertThat(calc.getDetectedTeeth()).isEqualTo(3);
        }

        @Test
        @DisplayName("해당 광원의 DETECTED 치아가 0개면 그 카테고리는 응답에서 뺀다 (0점·0% 를 내보내지 않음)")
        void noDetectedTeeth_categoryExcluded() {
            AnalysisResult white = result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 100.0);
            white.addToothArea(tooth(11, 0.0));
            white.addToothArea(tooth(12, 0.0));

            AnalysisResult uv = result(ViewType.UPPER_FRONT, LightType.UV_LIGHT, null);
            uv.addToothArea(undetected(11));
            uv.addToothArea(undetected(12));

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(white, uv));

            DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

            assertThat(response.getCategories()).extracting(RiskCategorySummary::getLesionType)
                    .containsExactly(LesionType.CALCULUS);
            assertThat(category(response, LesionType.CALCULUS).getScore()).isEqualTo(100);
        }

        @Test
        @DisplayName("광원별로 검출 치아 수가 달라도 분모를 섞지 않는다 (CALCULUS 4개, PLAQUE 2개)")
        void detectedTeethCountedPerLight() {
            AnalysisResult white = result(ViewType.LOWER_FRONT, LightType.WHITE_LIGHT, 100.0);
            white.addToothArea(tooth(31, 0.0));
            white.addToothArea(tooth(32, 0.0));
            white.addToothArea(tooth(33, 0.0));
            white.addToothArea(tooth(34, 0.0));

            AnalysisResult uv = result(ViewType.LOWER_FRONT, LightType.UV_LIGHT, 88.0);
            uv.addToothArea(tooth(31, 8.0));     // MEDIUM → affected
            uv.addToothArea(tooth(32, 0.0));
            uv.addToothArea(undetected(33));
            uv.addToothArea(undetected(34));

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(white, uv));

            DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

            RiskCategorySummary calc = category(response, LesionType.CALCULUS);
            assertThat(calc.getScore()).isEqualTo(100);
            assertThat(calc.getRiskLevel()).isEqualTo(RiskLevel.VERY_LOW);
            assertThat(calc.getAffectedTeeth()).isZero();
            assertThat(calc.getDetectedTeeth()).isEqualTo(4);

            RiskCategorySummary plaque = category(response, LesionType.PLAQUE);
            assertThat(plaque.getScore()).isEqualTo(88);
            assertThat(plaque.getRiskLevel()).isEqualTo(RiskLevel.LOW);
            assertThat(plaque.getAffectedTeeth()).isEqualTo(1);
            assertThat(plaque.getDetectedTeeth()).isEqualTo(2);
            assertThat(plaque.getAffectedRatio()).isEqualTo(50);
        }

        @Test
        @DisplayName("구역 점수가 여러 개면 평균, 구역 점수가 없는 구역은 DETECTED 치아 점수 평균으로 대체한다")
        void zoneAverage_withToothScoreFallback() {
            AnalysisResult upper = result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 90.0);
            upper.addToothArea(tooth(11, 0.0));
            upper.addToothArea(tooth(12, 3.0));

            // 구버전 결과: zoneScore 없음 → toothScore 100, 94 평균 = 97
            AnalysisResult lower = result(ViewType.LOWER_FRONT, LightType.WHITE_LIGHT, null);
            lower.addToothArea(tooth(31, 0.0));
            lower.addToothArea(tooth(32, 2.0));

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(upper, lower));

            RiskCategorySummary calc = category(dashboardService.getRisk(USER_ID), LesionType.CALCULUS);

            assertThat(calc.getScore()).isEqualTo(94);   // (90 + 97) / 2 = 93.5 → 94
            assertThat(calc.getRiskLevel()).isEqualTo(RiskLevel.LOW);
            assertThat(calc.getAffectedTeeth()).isEqualTo(2);
            assertThat(calc.getDetectedTeeth()).isEqualTo(4);
        }

        @Test
        @DisplayName("riskLevel 이 VERY_LOW 인 치아는 areaRatio 가 0 보다 커도 affectedTeeth 에 들어가지 않는다")
        void affectedTeeth_usesLowThresholdNotAnyLesion() {
            AnalysisResult white = result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 98.0);
            white.addToothArea(tooth(11, 1.0));   // VERY_LOW
            white.addToothArea(tooth(12, 1.9));   // VERY_LOW
            white.addToothArea(tooth(13, 2.0));   // LOW

            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(white));

            RiskCategorySummary calc = category(dashboardService.getRisk(USER_ID), LesionType.CALCULUS);

            assertThat(calc.getAffectedTeeth()).isEqualTo(1);
            assertThat(calc.getDetectedTeeth()).isEqualTo(3);
        }

        @Test
        @DisplayName("완료된 세션이 없으면 categories 가 빈 배열이다")
        void noSession_emptyCategories() {
            when(scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(
                    USER_ID, ScanSessionStatus.COMPLETED))
                    .thenReturn(Optional.empty());

            DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

            assertThat(response.getSessionId()).isNull();
            assertThat(response.getCategories()).isEmpty();
        }
    }

    @Nested
    @DisplayName("getScore - 기준 세션은 getReport/getRisk 와 같고, 이전 세션은 startedAt 이전 최신 1건")
    class GetScore {

        @Test
        @DisplayName("이전 세션이 있으면 scoreDiff 를 계산한다")
        void scoreDiff_fromPreviousSession() {
            ScanSession previous = session(9L, STARTED_AT.minusDays(1));
            when(scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullAndStartedAtBeforeOrderByStartedAtDesc(
                    eq(USER_ID), eq(ScanSessionStatus.COMPLETED), eq(STARTED_AT)))
                    .thenReturn(Optional.of(previous));
            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID))
                    .thenReturn(List.of(result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 90.0)));
            when(analysisResultRepository.findLatestSuccessBySessionId(9L))
                    .thenReturn(List.of(result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 82.0)));

            DashboardScoreResponse response = dashboardService.getScore(USER_ID);

            assertThat(response.getSessionId()).isEqualTo(SESSION_ID);
            assertThat(response.getScore()).isEqualTo(90);
            assertThat(response.getScoreDiff()).isEqualTo(8);
            assertThat(response.getScannedAt()).isEqualTo(STARTED_AT);
        }

        @Test
        @DisplayName("이전 세션이 없으면 scoreDiff 는 null")
        void scoreDiff_nullWithoutPrevious() {
            when(scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullAndStartedAtBeforeOrderByStartedAtDesc(
                    eq(USER_ID), eq(ScanSessionStatus.COMPLETED), any()))
                    .thenReturn(Optional.empty());
            when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID))
                    .thenReturn(List.of(result(ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, 90.0)));

            DashboardScoreResponse response = dashboardService.getScore(USER_ID);

            assertThat(response.getScore()).isEqualTo(90);
            assertThat(response.getScoreDiff()).isNull();
        }
    }

    // ------------------------------------------------------------------

    private RiskCategorySummary category(DashboardRiskResponse response, LesionType lesionType) {
        return response.getCategories().stream()
                .filter(c -> c.getLesionType() == lesionType)
                .findFirst()
                .orElseThrow(() -> new AssertionError(lesionType + " 카테고리가 없습니다"));
    }

    private ScanSession session(long id, LocalDateTime startedAt) {
        ScanSession s = ScanSession.builder()
                .userId(USER_ID)
                .deviceId(1L)
                .status(ScanSessionStatus.COMPLETED)
                .startedAt(startedAt)
                .build();
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    /** 광원이 연결된 구역 결과 1건. zoneScore 는 FastAPI 가 계산해 저장된 값(구버전이면 null). */
    private AnalysisResult result(ViewType viewType, LightType lightType, Double zoneScore) {
        ScanImage image = ScanImage.builder()
                .scanSession(session)
                .viewType(viewType)
                .lightType(lightType)
                .build();
        return AnalysisResult.builder()
                .scanImage(image)
                .viewType(viewType)
                .zoneScore(zoneScore)
                .zoneValid(zoneScore != null)
                .build();
    }

    /** DETECTED 치아. toothScore·riskLevel 은 분석 시점에 저장되는 값과 같은 식으로 채운다. */
    private AnalysisToothArea tooth(int fdi, double areaRatio) {
        return AnalysisToothArea.builder()
                .toothNumber(fdi)
                .status(ToothDetectionStatus.DETECTED)
                .lesionType(LesionType.CALCULUS)   // 라벨은 광원별로 모든 치아에 찍히므로 집계에 쓰지 않는다
                .areaRatio(areaRatio)
                .toothScore(ScoreCalculator.toothScore(areaRatio))
                .riskLevel(ScoreCalculator.riskLevelOfAreaRatio(areaRatio))
                .build();
    }

    private AnalysisToothArea undetected(int fdi) {
        return AnalysisToothArea.builder()
                .toothNumber(fdi)
                .status(ToothDetectionStatus.NOT_DETECTED)
                .lesionType(LesionType.CALCULUS)
                .areaRatio(null)
                .toothScore(null)
                .riskLevel(null)
                .build();
    }
}
