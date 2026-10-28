package com.habitooth.backend.domain.ai.client;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiPlaqueFluorescenceResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiReportResponse;
import com.habitooth.backend.domain.ai.dto.fastapi.FastApiTaskResultResponse;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CalculusCrossCheckResult;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.ai.dto.response.OverlayImageResult;
import com.habitooth.backend.domain.ai.service.AiAnalysisService;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.UUID;
import javax.imageio.ImageIO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;


@Slf4j
@Component
public class DemoFixtureAiAnalysisClient implements AiAnalysisClient {

    /** 시연 task 식별 접두어. {@link RoutingAiAnalysisClient} 가 이 접두어로 후속 호출을 이 클라이언트로 보낸다. */
    static final String TASK_ID_PREFIX = "demo-";

    private static final String FIXTURE_ROOT = "classpath:demo-analysis/";
    private static final String POLYGON_FIELD = "polygon";

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final FastApiResponseConverter converter = new FastApiResponseConverter();

    public DemoFixtureAiAnalysisClient(ObjectMapper objectMapper, ResourceLoader resourceLoader) {
        // 실제 FastAPI 응답에는 Spring DTO 에 없는 필드(zone, surface, zoneScoreBreakdown …)가 있어 무시해야 한다.
        this.objectMapper = objectMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.resourceLoader = resourceLoader;
    }

    public static boolean isDemoTaskId(String taskId) {
        return taskId != null && taskId.startsWith(TASK_ID_PREFIX);
    }

    @Override
    public String initTask(String missingTeethCsv, boolean demoMode) {
        return TASK_ID_PREFIX + UUID.randomUUID();
    }

    @Override
    public AiAnalyzeResponse analyzeWhite(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId
    ) {
        return analyze(taskId, scanImageId, imageResource, viewType, LightType.WHITE_LIGHT);
    }

    @Override
    public AiAnalyzeResponse analyzeUv(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId,
            String calculusTaskId
    ) {
        return analyze(taskId, scanImageId, imageResource, viewType, LightType.UV_LIGHT);
    }

    @Override
    public void cleanupTask(String taskId) {
        // 서버 측 task 가 없으므로 정리할 것이 없다.
        log.debug("[AI_DEMO] cleanup 생략. taskId={}", taskId);
    }

    /** 모형 사진은 실제 구강 기준 화질/구도 판정을 통과하지 못할 수 있어 항상 통과시킨다. */
    @Override
    public CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv,
            boolean demoMode
    ) {
        return CaptureQualityResponse.builder().needsRetake(false).build();
    }

    private AiAnalyzeResponse analyze(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            ViewType viewType,
            LightType lightType
    ) {
        String dir = FIXTURE_ROOT + viewType.name() + "/" + lightType.name() + "/";

        JsonNode reportNode = readRequiredJson(dir + "report.json", viewType, lightType);
        JsonNode resultNode = readRequiredJson(dir + "result.json", viewType, lightType);
        JsonNode fluorescenceNode = lightType == LightType.UV_LIGHT
                ? readOptionalJson(dir + "fluorescence.json")
                : null;

        double[] scale = polygonScale(reportNode, imageResource);
        if (scale != null) {
            scalePolygons(reportNode, scale[0], scale[1]);
            scalePolygons(resultNode, scale[0], scale[1]);
            scalePolygons(fluorescenceNode, scale[0], scale[1]);
        }

        try {
            FastApiReportResponse report = objectMapper.treeToValue(reportNode, FastApiReportResponse.class);
            FastApiTaskResultResponse result = objectMapper.treeToValue(resultNode, FastApiTaskResultResponse.class);
            CalculusCrossCheckResult crossCheck = fluorescenceNode == null
                    ? null
                    : converter.convertCrossCheck(
                            objectMapper.treeToValue(fluorescenceNode, FastApiPlaqueFluorescenceResponse.class));

            if (report.getResult() == null || result.getResult() == null) {
                throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
            }

            AiAnalyzeResponse response = converter.convertToAnalyzeResponse(
                    scanImageId, taskId, viewType, lightType, result, report, crossCheck);

            OverlayImageResult overlay = response.getOverlay() != null
                    ? response.getOverlay()
                    : loadOverlayPng(dir, reportNode);

            log.info("[AI_DEMO] 고정 결과 사용. viewType={}, lightType={}, scanImageId={}, scale={}",
                    viewType, lightType, scanImageId, scale == null ? "none" : scale[0] + "x" + scale[1]);

            return response.toBuilder().overlay(overlay).build();
        } catch (AiAnalysisHandler e) {
            throw e;
        } catch (IOException e) {
            log.error("[AI_DEMO] 고정 결과 JSON 파싱 실패. dir={}", dir, e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }

    private JsonNode readRequiredJson(String location, ViewType viewType, LightType lightType) {
        JsonNode node = readOptionalJson(location);
        if (node == null) {
            log.warn("[AI_DEMO] 고정 결과 없음. viewType={}, lightType={}, location={}", viewType, lightType, location);
            throw new AiAnalysisHandler(ErrorCode.AI_DEMO_FIXTURE_NOT_FOUND);
        }
        return node;
    }

    private JsonNode readOptionalJson(String location) {
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            return null;
        }
        try (InputStream in = resource.getInputStream()) {
            return objectMapper.readTree(in);
        } catch (IOException e) {
            log.error("[AI_DEMO] 고정 결과 읽기 실패. location={}", location, e);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }
    }

    /**
     * 고정 결과 좌표 프레임(report.overlay.width/height) → 업로드 이미지의 FastAPI 프레임 배율.
     * 프레임 정보가 없거나 이미지를 읽지 못하면 null(변환 안 함).
     */
    private double[] polygonScale(JsonNode reportNode, Resource imageResource) {
        JsonNode overlay = reportNode.path("result").path("overlay");
        int fixtureWidth = overlay.path("width").asInt(0);
        int fixtureHeight = overlay.path("height").asInt(0);
        if (fixtureWidth <= 0 || fixtureHeight <= 0) {
            return null;
        }

        int[] uploaded = readImageSize(imageResource);
        if (uploaded == null) {
            return null;
        }
        int[] target = AiAnalysisService.fastApiCoordinateSize(uploaded[0], uploaded[1]);
        double sx = (double) target[0] / fixtureWidth;
        double sy = (double) target[1] / fixtureHeight;
        if (Math.abs(sx - 1.0) < 1e-9 && Math.abs(sy - 1.0) < 1e-9) {
            return null;
        }
        return new double[]{sx, sy};
    }

    private int[] readImageSize(Resource imageResource) {
        if (imageResource == null) {
            return null;
        }
        try (InputStream in = imageResource.getInputStream()) {
            BufferedImage image = ImageIO.read(in);
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                log.warn("[AI_DEMO] 업로드 이미지 해상도를 읽지 못해 폴리곤 좌표를 변환하지 않는다.");
                return null;
            }
            return new int[]{image.getWidth(), image.getHeight()};
        } catch (IOException e) {
            log.warn("[AI_DEMO] 업로드 이미지 읽기 실패 → 폴리곤 좌표 변환 생략", e);
            return null;
        }
    }

    /** JSON 트리 안의 모든 {@code polygon} 배열의 x/y 를 배율로 곱한다(치아·치석·형광 치태 영역 전부). */
    static void scalePolygons(JsonNode node, double sx, double sy) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                JsonNode value = node.get(name);
                if (POLYGON_FIELD.equals(name) && value.isArray()) {
                    for (JsonNode point : value) {
                        if (point instanceof ObjectNode objectPoint) {
                            objectPoint.put("x", objectPoint.path("x").asDouble() * sx);
                            objectPoint.put("y", objectPoint.path("y").asDouble() * sy);
                        }
                    }
                } else {
                    scalePolygons(value, sx, sy);
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                scalePolygons(child, sx, sy);
            }
        }
    }

    private OverlayImageResult loadOverlayPng(String dir, JsonNode reportNode) {
        Resource png = resourceLoader.getResource(dir + "overlay.png");
        if (!png.exists()) {
            return null;
        }
        try (InputStream in = png.getInputStream()) {
            byte[] bytes = in.readAllBytes();
            JsonNode overlay = reportNode.path("result").path("overlay");
            Integer width = overlay.path("width").isInt() ? overlay.path("width").asInt() : null;
            Integer height = overlay.path("height").isInt() ? overlay.path("height").asInt() : null;
            return OverlayImageResult.builder().png(bytes).width(width).height(height).build();
        } catch (IOException e) {
            log.warn("[AI_DEMO] overlay.png 읽기 실패 → 오버레이 없이 진행. dir={}", dir, e);
            return null;
        }
    }
}
