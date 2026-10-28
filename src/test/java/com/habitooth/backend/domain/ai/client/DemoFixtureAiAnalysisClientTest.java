package com.habitooth.backend.domain.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.ai.dto.response.DetectedIssueResult;
import com.habitooth.backend.domain.ai.dto.response.ToothAreaResult;
import com.habitooth.backend.domain.ai.dto.response.ToothStatusResult;
import com.habitooth.backend.domain.ai.type.ToothDetectionStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.RiskLevel;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;

/**
 * 클래스패스의 실제 고정 결과(src/main/resources/demo-analysis)를 읽어 변환하는지 검증한다.
 * 고정 결과 파일을 고치면 이 테스트의 기대값도 같이 맞춰야 한다.
 */
class DemoFixtureAiAnalysisClientTest {

    private final DemoFixtureAiAnalysisClient client =
            new DemoFixtureAiAnalysisClient(new ObjectMapper(), new DefaultResourceLoader());

    @Test
    @DisplayName("initTask 는 FastAPI 를 호출하지 않고 demo- 접두어 taskId 를 만든다")
    void initTask_returnsDemoPrefixedTaskId() {
        String taskId = client.initTask("18,28", true);

        assertThat(taskId).startsWith("demo-");
        assertThat(DemoFixtureAiAnalysisClient.isDemoTaskId(taskId)).isTrue();
        assertThat(DemoFixtureAiAnalysisClient.isDemoTaskId("white-task")).isFalse();
        assertThat(DemoFixtureAiAnalysisClient.isDemoTaskId(null)).isFalse();
    }

    @Test
    @DisplayName("OUTER_CENTER 백색광: 고정 결과를 FastAPI 응답과 같은 규칙으로 변환하고 overlay.png 를 싣는다")
    void analyzeWhite_outerCenter_loadsFixture() throws IOException {
        // 고정 결과 프레임(1600×1200)과 같은 크기의 업로드 → 좌표 변환 없음
        AiAnalyzeResponse response = client.analyzeWhite(
                "demo-1", 7L, png(1600, 1200), "outer_center.jpg", ViewType.OUTER_CENTER, 10L);

        assertThat(response.getTaskId()).isEqualTo("demo-1");
        assertThat(response.getScanImageId()).isEqualTo(7L);
        assertThat(response.getViewType()).isEqualTo(ViewType.OUTER_CENTER);
        assertThat(response.getStatus()).isEqualTo("COMPLETED");
        assertThat(response.getZoneScore()).isEqualTo(96.3);
        assertThat(response.getZoneValid()).isTrue();
        assertThat(response.getDetectedToothCount()).isEqualTo(14);
        assertThat(response.getExpectedToothCount()).isEqualTo(14);
        assertThat(response.getScoreVersion()).isEqualTo("2.3");
        assertThat(response.getTotalCalculusRatio()).isEqualTo(0.9);
        assertThat(response.getTotalPlaqueRatio()).isEqualTo(0.0);
        assertThat(response.getCalculusCrossCheck()).isNull();

        assertThat(response.getTeeth()).hasSize(14)
                .extracting(ToothAreaResult::getToothNumber)
                .containsExactlyInAnyOrder(13, 12, 11, 21, 22, 23, 34, 33, 32, 31, 41, 42, 43, 44);
        assertThat(response.getIssues()).hasSize(3)
                .allSatisfy(issue -> assertThat(issue.getLesionType()).isEqualTo(LesionType.CALCULUS))
                .extracting(DetectedIssueResult::getToothNumber)
                .containsExactly(31, 41, 42);

        assertThat(response.getToothStatuses()).hasSize(14)
                .allSatisfy(status -> assertThat(status.getStatus()).isEqualTo(ToothDetectionStatus.DETECTED));
        ToothStatusResult tooth41 = response.getToothStatuses().stream()
                .filter(s -> s.getToothNumber() == 41).findFirst().orElseThrow();
        assertThat(tooth41.getAreaRatio()).isEqualTo(8.9);
        assertThat(tooth41.getToothScore()).isEqualTo(73.3);
        assertThat(tooth41.getRiskLevel()).isEqualTo(RiskLevel.MEDIUM);

        // 폴리곤은 고정 결과 그대로(치아 11 의 첫 점, 세그 파일 정규화 좌표 × 1600×1200)
        ToothAreaResult tooth11 = response.getTeeth().stream()
                .filter(t -> t.getToothNumber() == 11).findFirst().orElseThrow();
        assertThat(tooth11.getPolygon()).hasSize(24);
        assertThat(tooth11.getPolygon().get(0).getX()).isEqualTo(886.0);
        assertThat(tooth11.getPolygon().get(0).getY()).isEqualTo(259.0);

        assertThat(response.getOverlay()).isNotNull();
        assertThat(response.getOverlay().getPng()).isNotEmpty();
        assertThat(response.getOverlay().getWidth()).isEqualTo(1600);
        assertThat(response.getOverlay().getHeight()).isEqualTo(1200);
    }

    @Test
    @DisplayName("업로드 사진 해상도가 고정 결과 프레임과 다르면 치아·치석 폴리곤을 FastAPI 프레임 비율로 변환한다")
    void analyzeWhite_scalesPolygonsToUploadedImageFrame() throws IOException {
        // 800×600 업로드 → FastAPI 프레임도 800×600(1600 이하) → 배율 0.5
        AiAnalyzeResponse response = client.analyzeWhite(
                "demo-2", 8L, png(800, 600), "small.jpg", ViewType.OUTER_CENTER, 10L);

        ToothAreaResult tooth11 = response.getTeeth().stream()
                .filter(t -> t.getToothNumber() == 11).findFirst().orElseThrow();
        assertThat(tooth11.getPolygon().get(0).getX()).isCloseTo(443.0, within(1e-9));
        assertThat(tooth11.getPolygon().get(0).getY()).isCloseTo(129.5, within(1e-9));

        DetectedIssueResult issue31 = response.getIssues().stream()
                .filter(i -> i.getToothNumber() == 31).findFirst().orElseThrow();
        assertThat(issue31.getPolygon().get(0).getX()).isCloseTo(257.5, within(1e-9));
        assertThat(issue31.getPolygon().get(0).getY()).isCloseTo(408.5, within(1e-9));

        // 점수·오버레이는 변환과 무관
        assertThat(response.getZoneScore()).isEqualTo(96.3);
        assertThat(response.getOverlay().getWidth()).isEqualTo(1600);
    }

    @Test
    @DisplayName("긴 변이 1600 을 넘는 업로드는 FastAPI 가 축소하는 프레임(1600 기준)으로 변환한다")
    void analyzeWhite_largeUpload_scalesToFastApiMaxSide() throws IOException {
        // 3200×2400 → FastAPI 프레임 1600×1200 = 고정 결과 프레임 → 배율 1 (변환 없음)
        AiAnalyzeResponse response = client.analyzeWhite(
                "demo-3", 9L, png(3200, 2400), "large.jpg", ViewType.OUTER_CENTER, 10L);

        ToothAreaResult tooth11 = response.getTeeth().stream()
                .filter(t -> t.getToothNumber() == 11).findFirst().orElseThrow();
        assertThat(tooth11.getPolygon().get(0).getX()).isEqualTo(886.0);
    }

    @Test
    @DisplayName("이미지를 읽을 수 없으면 좌표 변환을 건너뛰고 고정 결과를 그대로 돌려준다")
    void analyzeWhite_unreadableImage_skipsScaling() {
        Resource notAnImage = new ByteArrayResource(new byte[]{1, 2, 3});

        AiAnalyzeResponse response = client.analyzeWhite(
                "demo-4", 10L, notAnImage, "broken.jpg", ViewType.OUTER_CENTER, 10L);

        ToothAreaResult tooth11 = response.getTeeth().stream()
                .filter(t -> t.getToothNumber() == 11).findFirst().orElseThrow();
        assertThat(tooth11.getPolygon().get(0).getX()).isEqualTo(886.0);
    }

    @Test
    @DisplayName("고정 결과가 없는 구역·광원은 AI_DEMO_FIXTURE_NOT_FOUND 로 실패한다")
    void analyze_missingFixture_throws() throws IOException {
        assertThatThrownBy(() -> client.analyzeWhite(
                "demo-5", 11L, png(1600, 1200), "x.jpg", ViewType.UPPER_LEFT_MOLAR, 10L))
                .isInstanceOf(AiAnalysisHandler.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_DEMO_FIXTURE_NOT_FOUND);

        assertThatThrownBy(() -> client.analyzeUv(
                "demo-6", 12L, png(1600, 1200), "uv.jpg", ViewType.LOWER_LEFT_MOLAR, 10L, "demo-5"))
                .isInstanceOf(AiAnalysisHandler.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_DEMO_FIXTURE_NOT_FOUND);
    }

    @Test
    @DisplayName("OUTER_CENTER UV: 형광 치태 결과로 변환되고(치태 없음) 치아 14개가 PLAQUE 상태로 실린다")
    void analyzeUv_outerCenter_loadsFluorescenceFixture() throws IOException {
        AiAnalyzeResponse response = client.analyzeUv(
                "demo-uv-1", 20L, png(1600, 1200), "uv.jpg", ViewType.OUTER_CENTER, 10L, "demo-1");

        assertThat(response.getZoneScore()).isEqualTo(100.0);
        assertThat(response.getZoneValid()).isTrue();
        assertThat(response.getScoreVersion()).isEqualTo("2.3");
        assertThat(response.getDetectedToothCount()).isEqualTo(14);
        assertThat(response.getTotalPlaqueRatio()).isEqualTo(0.0);
        assertThat(response.getTotalCalculusRatio()).isEqualTo(0.0);
        assertThat(response.getIssues()).isEmpty();
        assertThat(response.getTeeth()).hasSize(14);
        assertThat(response.getToothStatuses()).hasSize(14)
                .allSatisfy(status -> {
                    assertThat(status.getStatus()).isEqualTo(ToothDetectionStatus.DETECTED);
                    assertThat(status.getLesionType()).isEqualTo(LesionType.PLAQUE);
                    assertThat(status.getAreaRatio()).isEqualTo(0.0);
                    assertThat(status.getRiskLevel()).isEqualTo(RiskLevel.VERY_LOW);
                });
        assertThat(response.getCalculusCrossCheck()).isNull();   // fluorescence.json 없음
        assertThat(response.getOverlay()).isNotNull();
    }

    @Test
    @DisplayName("UPPER_RIGHT_PREMOLAR: 백색광은 치석 없이 100점, UV 는 15번 치태 1곳이 PLAQUE 병변으로 실린다")
    void analyze_upperRightPremolar_whiteAndUv() throws IOException {
        AiAnalyzeResponse white = client.analyzeWhite(
                "demo-w", 30L, png(1600, 1200), "w.jpg", ViewType.UPPER_RIGHT_PREMOLAR, 10L);
        assertThat(white.getZoneScore()).isEqualTo(100.0);
        assertThat(white.getTeeth()).extracting(ToothAreaResult::getToothNumber).containsExactly(16, 15, 14, 13);
        assertThat(white.getIssues()).isEmpty();
        assertThat(white.getToothStatuses()).hasSize(4)
                .allSatisfy(status -> assertThat(status.getRiskLevel()).isEqualTo(RiskLevel.VERY_LOW));

        AiAnalyzeResponse uv = client.analyzeUv(
                "demo-u", 31L, png(1600, 1200), "u.jpg", ViewType.UPPER_RIGHT_PREMOLAR, 10L, "demo-w");
        assertThat(uv.getZoneScore()).isEqualTo(96.6);
        assertThat(uv.getTotalPlaqueRatio()).isEqualTo(1.4);
        assertThat(uv.getIssues()).hasSize(1);
        DetectedIssueResult plaque = uv.getIssues().get(0);
        assertThat(plaque.getToothNumber()).isEqualTo(15);
        assertThat(plaque.getLesionType()).isEqualTo(LesionType.PLAQUE);
        assertThat(plaque.getConfidence()).isNull();   // 색 기반 판정이라 confidence 없음
        assertThat(plaque.getPolygon()).isNotEmpty();

        ToothStatusResult tooth15 = uv.getToothStatuses().stream()
                .filter(s -> s.getToothNumber() == 15).findFirst().orElseThrow();
        assertThat(tooth15.getStatus()).isEqualTo(ToothDetectionStatus.DETECTED);
        assertThat(tooth15.getLesionType()).isEqualTo(LesionType.PLAQUE);
        assertThat(tooth15.getAreaRatio()).isEqualTo(4.5);
        assertThat(tooth15.getToothScore()).isEqualTo(86.5);
        assertThat(tooth15.getRiskLevel()).isEqualTo(RiskLevel.LOW);
    }

    @Test
    @DisplayName("품질 검사는 항상 통과, cleanup 은 아무것도 하지 않는다")
    void checkQuality_alwaysPasses_andCleanupIsNoop() {
        CaptureQualityResponse quality = client.checkQuality(
                new ByteArrayResource(new byte[]{1}), "a.jpg", ViewType.OUTER_CENTER, LightType.WHITE_LIGHT,
                null, true);

        assertThat(quality.getNeedsRetake()).isFalse();
        assertThat(quality.getReason()).isNull();
        assertThatCode(() -> client.cleanupTask("demo-7")).doesNotThrowAnyException();
    }

    private static Resource png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new ByteArrayResource(out.toByteArray());
    }
}
