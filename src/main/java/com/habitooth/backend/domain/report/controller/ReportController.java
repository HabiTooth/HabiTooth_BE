package com.habitooth.backend.domain.report.controller;

import com.habitooth.backend.domain.report.dto.response.SingleImageReportResponse;
import com.habitooth.backend.domain.report.service.ReportService;
import com.habitooth.backend.global.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/reports")
@Tag(name = "Report API", description = "AI 분석 리포트 조회 관련 API")
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/scan-images/{scanImageId}")
    @Operation(
            summary = "단일 이미지 최신 AI 분석 리포트 조회",
            description = "scanImageId 기준으로 가장 최근 저장된 AI 분석 결과를 리포트 형태로 조회합니다."
    )
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "단일 이미지 AI 분석 리포트 조회 성공"
    )
    public ApiResponse<SingleImageReportResponse> getLatestSingleImageReport(
            @Parameter(description = "촬영 이미지 ID", example = "1")
            @PathVariable Long scanImageId
    ) {
        SingleImageReportResponse response = reportService.getLatestSingleImageReport(scanImageId);
        return ApiResponse.success(response);
    }
}