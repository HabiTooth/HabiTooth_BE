package com.habitooth.backend.domain.scan.controller;

import com.habitooth.backend.domain.scan.converter.ScanConverter;
import com.habitooth.backend.domain.scan.dto.request.ScanImageUploadRequestForSession;
import com.habitooth.backend.domain.scan.dto.request.ScanSessionCreateRequest;
import com.habitooth.backend.domain.scan.dto.response.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.dto.response.SessionAnalyzeResponse;
import com.habitooth.backend.domain.scan.dto.response.SessionReportResponse;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.domain.scan.service.ScanSessionService;
import com.habitooth.backend.global.annotation.SwaggerBody;
import com.habitooth.backend.global.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;


@RestController
@RequestMapping("/api/scan-sessions")
@RequiredArgsConstructor
@Tag(name = "Scan Session API", description = "촬영 세션 생성 및 분석 API")
public class ScanSessionController {
    private final ScanSessionService scanSessionService;
    private final ScanImageService scanImageService;

    @Operation(summary = "촬영 세션 생성")
    @PostMapping
    public ApiResponse<Long> createSession(
            @RequestBody ScanSessionCreateRequest request
    ) {
        Long sessionId = scanSessionService.createSession(
                request.getUserId(),
                request.getDeviceId()
        );

        return ApiResponse.success(sessionId);
    }
    @SwaggerBody(content = @Content(encoding = @Encoding(name = "metadata", contentType = MediaType.APPLICATION_JSON_VALUE)))
    @PostMapping(value = "/{sessionId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ScanImageUploadResponse> uploadImageToSession(
            @PathVariable Long sessionId,
            @RequestPart("file") MultipartFile file,
            @RequestPart("metadata") ScanImageUploadRequestForSession request
    ) {
        ScanImage scanImage = scanImageService.uploadFileToExistingSession(sessionId, request, file);
        return ApiResponse.success(ScanConverter.toScanImageUploadResponseDTO(scanImage));
    }

    @Operation(summary = "세션 단위 AI 분석 실행")
    @PostMapping("/{sessionId}/analyze")
    public ApiResponse<SessionAnalyzeResponse> analyzeSession(
            @PathVariable Long sessionId
    ) {
        SessionAnalyzeResponse response =
                scanSessionService.analyzeSession(sessionId);

        return ApiResponse.success(response);
    }

    @Operation(summary = "세션 리포트 조회")
    @GetMapping("/{sessionId}/report")
    public ApiResponse<SessionReportResponse> getReport(
            @PathVariable Long sessionId
    ) {
        SessionReportResponse response =
                scanSessionService.getSessionReport(sessionId);

        return ApiResponse.success(response);
    }

}
