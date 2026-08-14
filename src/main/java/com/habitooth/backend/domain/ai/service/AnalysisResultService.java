package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.converter.AiAnalysisConverter;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AnalysisResultService {

    private final AnalysisResultRepository analysisResultRepository;
    private final ScanImageService scanImageService;

    @Transactional
    public AnalysisResult save(Long userId, Long scanImageId, AiAnalyzeResponse response) {
        validateResponse(response);

        ScanImage scanImage = scanImageService.getScanImage(userId, scanImageId);

        AnalysisResult analysisResult = AiAnalysisConverter.toAnalysisResult(
                scanImage,
                response
        );

        return analysisResultRepository.save(analysisResult);
    }

    @Transactional(readOnly = true)
    public AnalysisResult getLatestByScanImageId(Long scanImageId) {
        return analysisResultRepository.findTopByScanImageIdOrderByCreatedAtDesc(scanImageId)
                .orElseThrow(() -> new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY));
    }

    private void validateResponse(AiAnalyzeResponse response) {
        if (response == null) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        if (response.getTeeth() == null || response.getTeeth().isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.AI_TOOTH_AREA_EMPTY);
        }
    }
}