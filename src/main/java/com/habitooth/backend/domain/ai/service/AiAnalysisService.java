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

    public AiAnalyzeResponse analyze(AiAnalyzeRequest request) {
        Resource imageResource = scanImageService.getImageResource(request.getScanImageId());
        String filename = scanImageService.getImageFilename(request.getScanImageId());

        return aiAnalysisClient.analyze(
                request.getScanImageId(),
                imageResource,
                filename,
                request.getViewType(),
                request.getLightType()
        );
    }
}
