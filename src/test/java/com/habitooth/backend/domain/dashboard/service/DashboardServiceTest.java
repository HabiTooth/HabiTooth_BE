package com.habitooth.backend.domain.dashboard.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.type.ToothDetectionStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.dashboard.dto.response.DashboardRiskResponse;
import com.habitooth.backend.domain.dashboard.dto.response.RiskCategorySummary;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("DashboardService.getRisk - 영향받은 치아 비율은 병변이 검출된 치아만 센다")
class DashboardServiceTest {

    private static final long USER_ID = 1L;
    private static final long SESSION_ID = 10L;

    @Mock
    private ScanSessionRepository scanSessionRepository;
    @Mock
    private AnalysisResultRepository analysisResultRepository;

    private DashboardService dashboardService;

    @BeforeEach
    void setUp() {
        dashboardService = new DashboardService(scanSessionRepository, analysisResultRepository);

        ScanSession session = ScanSession.builder()
                .userId(USER_ID)
                .deviceId(1L)
                .status(ScanSessionStatus.COMPLETED)
                .startedAt(LocalDateTime.now())
                .build();
        ReflectionTestUtils.setField(session, "id", SESSION_ID);

        when(scanSessionRepository.findFirstByUserIdAndStatusAndDeletedAtIsNullOrderByStartedAtDesc(
                USER_ID, ScanSessionStatus.COMPLETED))
                .thenReturn(Optional.of(session));
    }

    @Test
    @DisplayName("areaRatio 0 인 치아는 lesionType 라벨이 있어도 영향받은 치아로 세지 않는다")
    void affectedRatio_countsOnlyTeethWithLesion() {
        // 백색광 구역: 치아 4개 검출, 그중 1개만 치석 면적 있음 (라벨은 전부 CALCULUS)
        AnalysisResult calculus = result(ViewType.UPPER_FRONT);
        calculus.addToothArea(tooth(11, LesionType.CALCULUS, 0.0, RiskLevel.VERY_LOW));
        calculus.addToothArea(tooth(12, LesionType.CALCULUS, 0.0, RiskLevel.VERY_LOW));
        calculus.addToothArea(tooth(13, LesionType.CALCULUS, 0.0, RiskLevel.VERY_LOW));
        calculus.addToothArea(tooth(14, LesionType.CALCULUS, 3.5, RiskLevel.LOW));

        when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(calculus));

        DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

        assertThat(response.getSessionId()).isEqualTo(SESSION_ID);
        RiskCategorySummary summary = only(response, LesionType.CALCULUS);
        assertThat(summary.getAffectedRatio()).isEqualTo(25);   // 1 / 4
        assertThat(summary.getRiskLevel()).isEqualTo(RiskLevel.LOW);
    }

    @Test
    @DisplayName("같은 치아가 백색광·UV 양쪽에 있어도 분모는 치아 번호 기준으로 1번만 센다")
    void affectedRatio_denominatorIsDistinctTeethAcrossLights() {
        AnalysisResult calculus = result(ViewType.LOWER_FRONT);
        calculus.addToothArea(tooth(31, LesionType.CALCULUS, 0.0, RiskLevel.VERY_LOW));
        calculus.addToothArea(tooth(32, LesionType.CALCULUS, 12.0, RiskLevel.HIGH));

        AnalysisResult plaque = result(ViewType.LOWER_FRONT);
        plaque.addToothArea(tooth(31, LesionType.PLAQUE, 1.0, RiskLevel.VERY_LOW));
        plaque.addToothArea(tooth(32, LesionType.PLAQUE, 0.0, RiskLevel.VERY_LOW));

        when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID))
                .thenReturn(List.of(calculus, plaque));

        DashboardRiskResponse response = dashboardService.getRisk(USER_ID);

        assertThat(response.getCategories()).hasSize(2);
        RiskCategorySummary calc = only(response, LesionType.CALCULUS);
        assertThat(calc.getAffectedRatio()).isEqualTo(50);      // 32 만 / 치아 2개
        assertThat(calc.getRiskLevel()).isEqualTo(RiskLevel.HIGH);

        RiskCategorySummary plq = only(response, LesionType.PLAQUE);
        assertThat(plq.getAffectedRatio()).isEqualTo(50);       // 31 만 / 치아 2개
        assertThat(plq.getRiskLevel()).isEqualTo(RiskLevel.VERY_LOW);
    }

    @Test
    @DisplayName("미검출(NOT_DETECTED) 치아는 분모·분자 어디에도 들어가지 않는다")
    void affectedRatio_ignoresUndetectedTeeth() {
        AnalysisResult calculus = result(ViewType.UPPER_FRONT);
        calculus.addToothArea(tooth(11, LesionType.CALCULUS, 6.0, RiskLevel.MEDIUM));
        calculus.addToothArea(tooth(12, LesionType.CALCULUS, 0.0, RiskLevel.VERY_LOW));
        calculus.addToothArea(AnalysisToothArea.builder()
                .toothNumber(13)
                .status(ToothDetectionStatus.NOT_DETECTED)
                .lesionType(LesionType.CALCULUS)
                .areaRatio(null)
                .riskLevel(null)
                .build());

        when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(calculus));

        RiskCategorySummary summary = only(dashboardService.getRisk(USER_ID), LesionType.CALCULUS);

        assertThat(summary.getAffectedRatio()).isEqualTo(50);   // 11 / {11, 12}
        assertThat(summary.getRiskLevel()).isEqualTo(RiskLevel.MEDIUM);
    }

    @Test
    @DisplayName("병변이 하나도 없으면 라벨이 붙어 있어도 0% 다")
    void affectedRatio_zeroWhenNoLesion() {
        AnalysisResult plaque = result(ViewType.UPPER_FRONT);
        plaque.addToothArea(tooth(11, LesionType.PLAQUE, 0.0, RiskLevel.VERY_LOW));
        plaque.addToothArea(tooth(12, LesionType.PLAQUE, 0.0, RiskLevel.VERY_LOW));

        when(analysisResultRepository.findLatestSuccessBySessionId(SESSION_ID)).thenReturn(List.of(plaque));

        RiskCategorySummary summary = only(dashboardService.getRisk(USER_ID), LesionType.PLAQUE);

        assertThat(summary.getAffectedRatio()).isZero();
        assertThat(summary.getRiskLevel()).isEqualTo(RiskLevel.VERY_LOW);
    }

    private RiskCategorySummary only(DashboardRiskResponse response, LesionType lesionType) {
        return response.getCategories().stream()
                .filter(c -> c.getLesionType() == lesionType)
                .findFirst()
                .orElseThrow(() -> new AssertionError(lesionType + " 카테고리가 없습니다"));
    }

    private AnalysisResult result(ViewType viewType) {
        return AnalysisResult.builder()
                .viewType(viewType)
                .zoneScore(90.0)
                .build();
    }

    private AnalysisToothArea tooth(int fdi, LesionType lesionType, double areaRatio, RiskLevel riskLevel) {
        return AnalysisToothArea.builder()
                .toothNumber(fdi)
                .status(ToothDetectionStatus.DETECTED)
                .lesionType(lesionType)
                .areaRatio(areaRatio)
                .toothScore(Math.max(0.0, 100.0 - 3.0 * areaRatio))
                .riskLevel(riskLevel)
                .build();
    }
}
