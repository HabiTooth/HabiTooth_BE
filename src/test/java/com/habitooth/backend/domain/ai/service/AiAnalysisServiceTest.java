package com.habitooth.backend.domain.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.client.FastApiAiAnalysisClient;
import com.habitooth.backend.domain.ai.dto.response.CaptureQualityResponse;
import com.habitooth.backend.domain.ai.repository.AnalysisDetectedIssueRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisToothAreaRepository;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.domain.user.entity.UserMissingTooth;
import com.habitooth.backend.domain.user.repository.UserMissingToothRepository;
import com.habitooth.backend.domain.user.repository.UserRepository;
import com.habitooth.backend.global.error.CustomException;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAnalysisServiceTest {

    private static final long USER_ID = 1L;
    private static final long SESSION_ID = 10L;

    @Mock
    private FastApiAiAnalysisClient aiAnalysisClient;
    @Mock
    private ScanImageService scanImageService;
    @Mock
    private ScanSessionRepository scanSessionRepository;
    @Mock
    private ScanImageRepository scanImageRepository;
    @Mock
    private AnalysisResultService analysisResultService;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private AnalysisDetectedIssueRepository analysisDetectedIssueRepository;
    @Mock
    private AnalysisResultRepository analysisResultRepository;
    @Mock
    private AnalysisToothAreaRepository analysisToothAreaRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserMissingToothRepository userMissingToothRepository;

    @InjectMocks
    private AiAnalysisService aiAnalysisService;

    private ScanSession session;
    private MultipartFile file;

    @BeforeEach
    void setUp() {
        session = ScanSession.builder().userId(USER_ID).deviceId(100L).build();
        ReflectionTestUtils.setField(session, "id", SESSION_ID);

        file = mock(MultipartFile.class);
    }

    @Test
    @DisplayName("존재하지 않거나 남의 세션이면 SESSION_NOT_FOUND")
    void checkCaptureQuality_sessionNotFound_throws() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SESSION_NOT_FOUND);
    }

    @Test
    @DisplayName("판정 통과(needsRetake=false) - 판정 결과를 그대로 반환")
    void checkCaptureQuality_pass_returnsResponse() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.of(session));
        when(userMissingToothRepository.findAllByUserId(USER_ID)).thenReturn(List.of());
        when(file.getResource()).thenReturn(mock(Resource.class));
        when(file.getOriginalFilename()).thenReturn("test.jpg");

        CaptureQualityResponse expected = CaptureQualityResponse.builder().needsRetake(false).build();
        when(aiAnalysisClient.checkQuality(any(), anyString(), eq(ViewType.UPPER_RIGHT_MOLAR),
                eq(LightType.WHITE_LIGHT), isNull()))
                .thenReturn(expected);

        CaptureQualityResponse response = aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT);

        assertThat(response.getNeedsRetake()).isFalse();
    }

    @Test
    @DisplayName("판정 실패(needsRetake=true) - reason/message 를 그대로 반환")
    void checkCaptureQuality_needsRetake_returnsResponse() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.of(session));
        when(userMissingToothRepository.findAllByUserId(USER_ID)).thenReturn(List.of());
        when(file.getResource()).thenReturn(mock(Resource.class));
        when(file.getOriginalFilename()).thenReturn("test.jpg");

        CaptureQualityResponse expected = CaptureQualityResponse.builder()
                .needsRetake(true)
                .reason("TOOTH_NOT_DETECTED")
                .message("치아가 1개만 인식되었습니다 (예상 3개). 각도와 거리를 확인해주세요.")
                .build();
        when(aiAnalysisClient.checkQuality(any(), anyString(), any(), any(), any()))
                .thenReturn(expected);

        CaptureQualityResponse response = aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT);

        assertThat(response.getNeedsRetake()).isTrue();
        assertThat(response.getReason()).isEqualTo("TOOTH_NOT_DETECTED");
    }

    @Test
    @DisplayName("결손치가 있으면 FDI 번호를 콤마 CSV로 만들어 클라이언트에 전달")
    void checkCaptureQuality_missingTeeth_buildsCsv() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.of(session));
        when(userMissingToothRepository.findAllByUserId(USER_ID)).thenReturn(List.of(
                UserMissingTooth.of(USER_ID, 18),
                UserMissingTooth.of(USER_ID, 28)
        ));
        when(file.getResource()).thenReturn(mock(Resource.class));
        when(file.getOriginalFilename()).thenReturn("test.jpg");
        when(aiAnalysisClient.checkQuality(any(), anyString(), any(), any(), any()))
                .thenReturn(CaptureQualityResponse.builder().needsRetake(false).build());

        aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT);

        ArgumentCaptor<String> csvCaptor = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(aiAnalysisClient).checkQuality(
                any(), anyString(), any(), any(), csvCaptor.capture());
        assertThat(csvCaptor.getValue()).isEqualTo("18,28");
    }

    @Test
    @DisplayName("AI 서버 연결 실패 - fail-open, needsRetake=false 로 통과시키고 예외를 던지지 않는다")
    void checkCaptureQuality_aiServerUnavailable_failsOpen() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.of(session));
        when(userMissingToothRepository.findAllByUserId(USER_ID)).thenReturn(List.of());
        when(file.getResource()).thenReturn(mock(Resource.class));
        when(file.getOriginalFilename()).thenReturn("test.jpg");
        when(aiAnalysisClient.checkQuality(any(), anyString(), any(), any(), any()))
                .thenThrow(new AiAnalysisHandler(ErrorCode.AI_QUALITY_CHECK_UNAVAILABLE));

        CaptureQualityResponse response = aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT);

        assertThat(response.getNeedsRetake()).isFalse();
    }

    @Test
    @DisplayName("FastAPI가 요청 자체를 거부(isSuccess=false 유래) - fail-open 대상이 아니라 그대로 전파")
    void checkCaptureQuality_invalidRequest_propagates() {
        when(scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(SESSION_ID, USER_ID))
                .thenReturn(Optional.of(session));
        when(userMissingToothRepository.findAllByUserId(USER_ID)).thenReturn(List.of());
        when(file.getResource()).thenReturn(mock(Resource.class));
        when(file.getOriginalFilename()).thenReturn("test.jpg");
        when(aiAnalysisClient.checkQuality(any(), anyString(), any(), any(), any()))
                .thenThrow(new AiAnalysisHandler(ErrorCode.AI_QUALITY_CHECK_INVALID_REQUEST));

        assertThatThrownBy(() -> aiAnalysisService.checkCaptureQuality(
                USER_ID, SESSION_ID, file, ViewType.UPPER_RIGHT_MOLAR, LightType.WHITE_LIGHT))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_QUALITY_CHECK_INVALID_REQUEST);
    }
}
