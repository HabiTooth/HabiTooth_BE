package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 계정의 시연 모드(demoMode)에 따라 FastAPI 호출과 고정 응답을 가름
 */
@Primary
@Component
@RequiredArgsConstructor
public class RoutingAiAnalysisClient implements AiAnalysisClient {

    private final FastApiAiAnalysisClient fastApiClient;
    private final DemoFixtureAiAnalysisClient demoClient;

    @Override
    public String initTask(String missingTeethCsv, boolean demoMode) {
        return byFlag(demoMode).initTask(missingTeethCsv, demoMode);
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
        return byTask(taskId).analyzeWhite(taskId, scanImageId, imageResource, filename, viewType, sessionId);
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
        return byTask(taskId).analyzeUv(
                taskId, scanImageId, imageResource, filename, viewType, sessionId, calculusTaskId);
    }

    @Override
    public void cleanupTask(String taskId) {
        byTask(taskId).cleanupTask(taskId);
    }

    @Override
    public CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv,
            boolean demoMode
    ) {
        return byFlag(demoMode).checkQuality(
                imageResource, filename, viewType, lightType, missingTeethCsv, demoMode);
    }

    private AiAnalysisClient byFlag(boolean demoMode) {
        return demoMode ? demoClient : fastApiClient;
    }

    private AiAnalysisClient byTask(String taskId) {
        return DemoFixtureAiAnalysisClient.isDemoTaskId(taskId) ? demoClient : fastApiClient;
    }
}
