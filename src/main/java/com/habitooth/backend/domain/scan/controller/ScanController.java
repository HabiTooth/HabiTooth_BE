package com.habitooth.backend.domain.scan.controller;

import com.habitooth.backend.domain.scan.dto.ScanImageUploadRequest;
import com.habitooth.backend.domain.scan.dto.ScanImageUploadResponse;
import com.habitooth.backend.domain.scan.entity.ScanImageType;
import com.habitooth.backend.domain.scan.entity.ScanRegion;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.global.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/scan")
@Tag(name = "Scan API", description = "촬영 이미지 업로드 관련 API")
public class ScanController {

    private final ScanImageService scanService;

    @Operation(summary = "촬영 이미지 업로드")
    @PostMapping(value = "/upload", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
    public ApiResponse<ScanImageUploadResponse> uploadImage(
            @RequestParam Long userId,
            @RequestParam Long deviceId,
            @RequestParam ScanImageType imageType,
            @RequestParam ScanRegion region,
            @RequestPart("file") MultipartFile file
    ) {
        ScanImageUploadRequest request = ScanImageUploadRequest.builder()
                .userId(userId)
                .deviceId(deviceId)
                .imageType(imageType)
                .region(region)
                .build();

        ScanImageUploadResponse response = scanService.uploadImage(request, file);

        return ApiResponse.success(response);
    }
}
