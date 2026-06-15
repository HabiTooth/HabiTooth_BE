package com.habitooth.backend.domain.ai.service;

import com.habitooth.backend.domain.ai.client.AiAnalysisClient;
import com.habitooth.backend.domain.ai.dto.request.AiAnalyzeRequest;
import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiAnalysisService {
    private final AiAnalysisClient aiAnalysisClient;
    private final ScanImageService scanImageService;
    private final AnalysisResultService analysisResultService;

    public AiAnalyzeResponse analyzeSingleImage(AiAnalyzeRequest request) {
        Long scanImageId = request.getScanImageId();

        try {
            // 1) 이미지 리소스 가져오기
//            log.info("Fetching image resource for scanImageId={}", scanImageId);
            Resource imageResource = scanImageService.getImageResource(scanImageId);
            String filename = scanImageService.getImageFilename(scanImageId);
//            log.info("Image filename: {}", filename);

            // 2) FastAPI 호출
            log.info("Calling AI client for scanImageId={}, viewType={}, lightType={}",
                    scanImageId, request.getViewType(), request.getLightType());
            AiAnalyzeResponse response = aiAnalysisClient.analyze(
                    scanImageId,
                    imageResource,
                    filename,
                    request.getViewType(),
                    request.getLightType()
            );

//            log.info("AI Response received: {}", response);

            // 3) DB 저장
            analysisResultService.save(scanImageId, response);
//            log.info("AnalysisResult saved for scanImageId={}", scanImageId);

            return response;

        } catch (Exception e) {
            log.error("Error during analyzeSingleImage for scanImageId={}", scanImageId, e);
            throw e; // 필요하면 예외 재던지기
        }
    }
}
