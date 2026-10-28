package com.habitooth.backend.domain.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

@ExtendWith(MockitoExtension.class)
class RoutingAiAnalysisClientTest {

    @Mock
    private FastApiAiAnalysisClient fastApiClient;
    @Mock
    private DemoFixtureAiAnalysisClient demoClient;
    @InjectMocks
    private RoutingAiAnalysisClient routing;

    private final Resource image = new ByteArrayResource(new byte[]{1});

    @Test
    @DisplayName("demoMode=false 면 initTask·checkQuality 를 FastAPI 로 보낸다")
    void normalAccount_goesToFastApi() {
        when(fastApiClient.initTask("18", false)).thenReturn("white-task");
        CaptureQualityResponse quality = CaptureQualityResponse.builder().needsRetake(true).build();
        when(fastApiClient.checkQuality(any(), anyString(), any(), any(), any(), eq(false))).thenReturn(quality);

        assertThat(routing.initTask("18", false)).isEqualTo("white-task");
        assertThat(routing.checkQuality(image, "a.jpg", ViewType.UPPER_FRONT, LightType.WHITE_LIGHT, "18", false))
                .isSameAs(quality);
        verifyNoInteractions(demoClient);
    }

    @Test
    @DisplayName("demoMode=true 면 initTask·checkQuality 를 고정 응답 클라이언트로 보낸다")
    void demoAccount_goesToDemoClient() {
        when(demoClient.initTask(null, true)).thenReturn("demo-1");
        CaptureQualityResponse quality = CaptureQualityResponse.builder().needsRetake(false).build();
        when(demoClient.checkQuality(any(), anyString(), any(), any(), any(), eq(true))).thenReturn(quality);

        assertThat(routing.initTask(null, true)).isEqualTo("demo-1");
        assertThat(routing.checkQuality(image, "a.jpg", ViewType.OUTER_CENTER, LightType.WHITE_LIGHT, null, true))
                .isSameAs(quality);
        verifyNoInteractions(fastApiClient);
    }

    @Test
    @DisplayName("taskId 접두어로 analyzeWhite/analyzeUv/cleanupTask 를 가른다")
    void followUpCalls_routeByTaskIdPrefix() {
        AiAnalyzeResponse demoWhite = AiAnalyzeResponse.builder().taskId("demo-1").build();
        AiAnalyzeResponse fastApiUv = AiAnalyzeResponse.builder().taskId("uv-task").build();
        when(demoClient.analyzeWhite(eq("demo-1"), eq(1L), any(), anyString(), eq(ViewType.OUTER_CENTER), eq(10L)))
                .thenReturn(demoWhite);
        when(fastApiClient.analyzeUv(eq("uv-task"), eq(2L), any(), anyString(), eq(ViewType.UPPER_FRONT), eq(10L),
                eq("white-task")))
                .thenReturn(fastApiUv);

        assertThat(routing.analyzeWhite("demo-1", 1L, image, "w.jpg", ViewType.OUTER_CENTER, 10L)).isSameAs(demoWhite);
        assertThat(routing.analyzeUv("uv-task", 2L, image, "u.jpg", ViewType.UPPER_FRONT, 10L, "white-task"))
                .isSameAs(fastApiUv);

        routing.cleanupTask("demo-1");
        routing.cleanupTask("white-task");
        verify(demoClient).cleanupTask("demo-1");
        verify(fastApiClient).cleanupTask("white-task");
    }
}
