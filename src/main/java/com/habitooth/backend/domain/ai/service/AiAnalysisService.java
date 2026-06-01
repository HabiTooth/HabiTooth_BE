package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.client.AiAnalysisClient;
import com.habitooth.backend.domain.ai.dto.request.AiAnalyzeRequest;
import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AiAnalysisService {
    private final AiAnalysisClient aiAnalysisClient;
    private final ScanImageService scanImageService;
    private final AnalysisResultService analysisResultService;

    public AiAnalyzeResponse analyze(AiAnalyzeRequest request) {
        Long scanImageId = request.getScanImageId();

        Resource imageResource = scanImageService.getImageResource(request.getScanImageId());
        String filename = scanImageService.getImageFilename(request.getScanImageId());

        AiAnalyzeResponse response = aiAnalysisClient.analyze(
                scanImageId,
                imageResource,
                filename,
                request.getViewType(),
                request.getLightType()
        );

        analysisResultService.save(scanImageId, response);

        return response;
    }
}
