package com.habitooth.backend.domain.scan.controller;

import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.dto.response.SessionAnalysisResult;
import com.habitooth.backend.domain.ai.dto.response.SessionAnalyzeResponse;
import com.habitooth.backend.domain.ai.service.AiAnalysisService;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.scan.converter.ScanConverter;
import com.habitooth.backend.domain.scan.dto.request.ScanImageUploadRequestForSession;
import com.habitooth.backend.domain.scan.dto.response.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.dto.response.ScanCaptureStatusResponse;
import com.habitooth.backend.domain.scan.dto.response.MeshCoordinateResponse;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.domain.scan.service.ScanSessionService;
import com.habitooth.backend.domain.user.security.CustomUserDetails;
import com.habitooth.backend.global.annotation.SwaggerBody;
import com.habitooth.backend.global.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;


@RestController
@RequestMapping("/api/scan-sessions")
@RequiredArgsConstructor
@Tag(name = "Scan Session API", description = "촬영 세션 생성 및 분석 API")
public class ScanSessionController {
    private final ScanSessionService scanSessionService;
    private final ScanImageService scanImageService;
    private final AiAnalysisService aiAnalysisService;

    @Operation(summary = "촬영 세션 생성")
    @PostMapping
    public ApiResponse<Long> createSession(
        @AuthenticationPrincipal CustomUserDetails userDetails,
        @RequestParam Long deviceId
    ) {
        Long sessionId = scanSessionService.createSession(
                userDetails.getUserId(),
                deviceId
        );

        return ApiResponse.success(sessionId);
    }

    @SwaggerBody(content = @Content(encoding = @Encoding(name = "metadata", contentType = MediaType.APPLICATION_JSON_VALUE)))
    @PostMapping(value = "/{sessionId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ScanImageUploadResponse> uploadImageToSession(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long sessionId,
            @RequestPart("file") MultipartFile file,
            @RequestPart("metadata") ScanImageUploadRequestForSession request
    ) {
        scanSessionService.validateImageUpload(
                userDetails.getUserId(),
                sessionId,
                request.getViewType(),
                request.getLightType()
        );

        ScanImage scanImage = scanImageService.uploadFileToExistingSession(sessionId, request, file);
        return ApiResponse.success(ScanConverter.toScanImageUploadResponseDTO(scanImage));
    }


    @Operation(
            summary = "세션 촬영 진행 상태 조회",
            description = "13개 구역 중 현재 촬영된 구역과 분석 가능 여부를 반환합니다."
    )
    @GetMapping("/{sessionId}/capture-status")
    public ApiResponse<ScanCaptureStatusResponse> getCaptureStatus(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long sessionId
    ) {
        return ApiResponse.success(
                scanSessionService.getCaptureStatus(userDetails.getUserId(), sessionId)
        );
    }

    @Operation(summary = "세션 단위 AI 분석 실행", description = "쿼리 파라미터 target(PLAQUE 또는 CALCULUS)이 없으면 전체 분석을, 있으면 해당 병변만 분석합니다.")
    @PostMapping("/{sessionId}/analyze")
    public ApiResponse<SessionAnalyzeResponse> analyzeSession(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long sessionId,
            @RequestParam(required = false) LesionType target
    ) {

        // 1. 서비스 레이어로부터 각 이미지별 분석 결과 리스트를 수신
        SessionAnalysisResult sessionResult = aiAnalysisService.analyzeSession(userDetails.getUserId(), sessionId, target);

        // 2. 컨트롤러 반환 타입인 SessionAnalyzeResponse 객체로 래핑
        SessionAnalyzeResponse response = new SessionAnalyzeResponse(sessionId, sessionResult.getImageResults());

        return ApiResponse.success(response);
    }

    @Operation(summary = "세션 리포트 조회")
    @GetMapping("/{sessionId}/report")
    public ApiResponse<MeshCoordinateResponse> getReport(
            @PathVariable Long sessionId
    ) {
        MeshCoordinateResponse response =
                scanSessionService.getSessionReport(sessionId);

        return ApiResponse.success(response);
    }

}
