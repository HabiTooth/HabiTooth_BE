package com.habitooth.backend.domain.report.service;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.report.converter.ReportConverter;
import com.habitooth.backend.domain.report.dto.response.SingleImageReportResponse;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReportService {

    private final AnalysisResultRepository analysisResultRepository;

    @Transactional(readOnly = true)
    public SingleImageReportResponse getLatestSingleImageReport(Long scanImageId) {
        AnalysisResult analysisResult = analysisResultRepository
                .findTopByScanImageIdOrderByCreatedAtDesc(scanImageId)
                .orElseThrow(() -> new AiAnalysisHandler(ErrorCode.ANALYSIS_RESULT_NOT_FOUND));

        return ReportConverter.toSingleImageReportResponse(analysisResult);
    }
}