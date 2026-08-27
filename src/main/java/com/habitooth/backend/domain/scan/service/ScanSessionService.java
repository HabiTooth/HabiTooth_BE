package com.habitooth.backend.domain.scan.service;

import com.habitooth.backend.domain.ai.dto.request.AiAnalyzeRequest;
import com.habitooth.backend.domain.ai.dto.response.AiAnalyzeResponse;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.service.AiAnalysisService;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.scan.dto.AnalysisResultSummary;
import com.habitooth.backend.domain.scan.dto.response.SessionAnalyzeResponse;
import com.habitooth.backend.domain.scan.dto.response.MeshCoordinateResponse;
import com.habitooth.backend.domain.scan.dto.ToothSummary;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import org.flywaydb.core.internal.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
public class ScanSessionService {
    private static final Logger log = LoggerFactory.getLogger(ScanSessionService.class);
    private final ScanSessionRepository scanSessionRepository;
    private final ScanImageRepository scanImageRepository;
    private final AiAnalysisService aiAnalysisService;
    private final AnalysisResultRepository analysisResultRepository;

    // 1. 세션 생성
    public Long createSession(Long userId, Long deviceId) {

        ScanSession session = ScanSession.create(userId, deviceId);

        ScanSession saved = scanSessionRepository.save(session);

        return saved.getId();
    }
    // 2. 세션 이미지 추가 (이미 업로드된 구조 가정)
    public void addImageToSession(Long sessionId, ScanImage image) {

        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));


        scanImageRepository.save(image);
    }
    @Transactional
    public SessionAnalyzeResponse analyzeSession(Long userId, Long sessionId, LesionType target) {

        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(()-> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        List<ScanImage> images = scanImageRepository.findAllByScanSessionId(sessionId);



        if (images.isEmpty()) {
            throw new ScanHandler(ErrorCode.SCAN_IMAGE_NOT_FOUND);
        }

        session.updateStatus(ScanSessionStatus.SCANNING);

        List<Long> resultIds = new ArrayList<>();
        int totalScore = 0;

        List<AnalysisResultSummary> summaries = new ArrayList<>();


        for(ScanImage image : images) {
            // 1. AI 분석 (single image 재사용)
            log.info(image.getId().toString() + " , " + image.getLightType().toString());
            AiAnalyzeResponse aiResponse = aiAnalysisService.analyzeSingleImage(userId, toRequest(image));

            log.info(aiResponse.toString());

            // 2. AnalysisResult 생성
            AnalysisResult result = AnalysisResult.builder()
                    .scanImage(image)
                    .analysisStatus(AnalysisStatus.SUCCESS)
                    .viewType(aiResponse.getViewType())
                    .aiTaskId(aiResponse.getTaskId())
                    .totalScore(aiResponse.getTotalScore())
                    .recommendation(aiResponse.getRecommendation())
                    .build();

            // 3. tooth areas
            aiResponse.getTeeth().forEach(t -> {
                AnalysisToothArea area = AnalysisToothArea.builder()
                        .toothNumber(t.getToothNumber())
                        .templateRegionId(t.getTemplateRegionId())
                        .polygonJson(toJson(t.getPolygon()))
                        .build();

                result.addToothArea(area);
            });

            // 4. detected issues
            aiResponse.getIssues().stream()
                    .filter(i -> i.getConfidence() >= 0.5)
                    .forEach(i -> {

                        AnalysisDetectedIssue issue =
                                AnalysisDetectedIssue.builder()
                                        .toothNumber(i.getToothNumber())
                                        .templateRegionId(i.getTemplateRegionId())
                                        .lesionType(i.getLesionType())
                                        .riskLevel(i.getRiskLevel())
                                        .confidence(i.getConfidence())
                                        .polygonJson(toJson(i.getPolygon()))
                                        .build();

                        result.addDetectedIssue(issue);
                    });

            AnalysisResult saved = analysisResultRepository.save(result);

            resultIds.add(saved.getId());
            totalScore += aiResponse.getTotalScore();

            summaries.add(
                    AnalysisResultSummary.builder()
                            .analysisResultId(saved.getId())
                            .score(aiResponse.getTotalScore())
                            .viewType(aiResponse.getViewType())
                            .build()
            );
        }

        session.updateStatus(ScanSessionStatus.COMPLETED);

        return SessionAnalyzeResponse.builder()
                .sessionId(sessionId)
                .analysisResultSummaries(summaries)
                .averageScore(totalScore / images.size())
                .build();
    }

    // 4. 세션 리포트
    @Transactional(readOnly = true)
    public MeshCoordinateResponse getSessionReport(Long sessionId) {
        // 1. session → images
        List<ScanImage> images =
                scanImageRepository.findAllByScanSessionId(sessionId);

        if (images.isEmpty()) {
            throw new ScanHandler(ErrorCode.NO_IMAGES_IN_SESSION);
        }

        // 2. imageIds 추출
        List<Long> imageIds = images.stream()
                .map(ScanImage::getId)
                .toList();

        // 3. images → analysis results
        List<AnalysisResult> results =
                analysisResultRepository.findAllByScanImage_IdIn(imageIds);


        if (results.isEmpty()) {
            throw new ScanHandler(ErrorCode.ANALYSIS_RESULT_NOT_FOUND);
        }

        int avgScore = (int) results.stream()
                .mapToInt(r -> r.getTotalScore() == null ? 0 : r.getTotalScore())
                .average()
                .orElse(0);

        Map<Integer, ToothSummary> map = new HashMap<>();

        for (AnalysisResult r : results) {

            for (AnalysisDetectedIssue i : r.getDetectedIssues()) {

                map.compute(i.getToothNumber(), (k, v) -> {

                    if (v == null) {
                        return ToothSummary.builder()
                                .toothNumber(k)
                                .issueCount(1)
                                .riskScore(i.getConfidence())
                                .build();
                    }

                    return ToothSummary.builder()
                            .toothNumber(k)
                            .riskScore(Math.max(v.getRiskScore(), i.getConfidence()))
                            .issueCount(v.getIssueCount() + 1)
                            .build();
                });
            }
        }

        return MeshCoordinateResponse.builder()
                .sessionId(sessionId)
                .averageScore(avgScore)
                .toothSummaries(new ArrayList<>(map.values()))
                .build();
    }

    private AiAnalyzeRequest toRequest(ScanImage image) {
        return AiAnalyzeRequest.builder()
                .scanImageId(image.getId())
                .viewType(image.getViewType())
                .lightType(image.getLightType())
                .build();
    }

    private String toJson(Object polygon) {
        return JsonUtils.toJson(polygon);
    }
}
