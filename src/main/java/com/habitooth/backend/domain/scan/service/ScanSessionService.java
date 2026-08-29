package com.habitooth.backend.domain.scan.service;

import com.habitooth.backend.domain.ai.dto.response.SessionAnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.service.AiAnalysisService;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.dto.AnalysisResultSummary;
import com.habitooth.backend.domain.scan.dto.response.SessionAnalyzeResponse;
import com.habitooth.backend.domain.scan.dto.response.MeshCoordinateResponse;
import com.habitooth.backend.domain.scan.dto.response.ScanCaptureStatusResponse;
import com.habitooth.backend.domain.scan.dto.ToothSummary;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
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
    private static final int TOTAL_ZONE_COUNT = 13;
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


    @Transactional(readOnly = true)
    public void validateImageUpload(
            Long userId,
            Long sessionId,
            ViewType viewType,
            LightType lightType
    ) {
        scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(sessionId, userId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        if (scanImageRepository.existsByScanSessionIdAndViewTypeAndLightType(
                sessionId, viewType, lightType
        )) {
            // TODO: ErrorCode.DUPLICATE_SCAN_ZONE 추가 후 ScanHandler로 교체
            throw new IllegalStateException(
                    "이미 촬영된 구역입니다. viewType=" + viewType
                            + ", lightType=" + lightType
            );
        }
    }

    @Transactional(readOnly = true)
    public ScanCaptureStatusResponse getCaptureStatus(Long userId, Long sessionId) {
        scanSessionRepository.findByIdAndUserIdAndDeletedAtIsNull(sessionId, userId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        List<ScanImage> images = scanImageRepository.findAllByScanSessionId(sessionId);

        List<ScanCaptureStatusResponse.CapturedZone> capturedZones = images.stream()
                .map(image -> ScanCaptureStatusResponse.CapturedZone.builder()
                        .scanImageId(image.getId())
                        .viewType(image.getViewType())
                        .lightType(image.getLightType())
                        .build())
                .toList();

        int capturedZoneCount = (int) images.stream()
                .map(ScanImage::getViewType)
                .distinct()
                .count();

        return ScanCaptureStatusResponse.builder()
                .sessionId(sessionId)
                .uploadedImageCount(images.size())
                .capturedZoneCount(capturedZoneCount)
                .totalZoneCount(TOTAL_ZONE_COUNT)
                .canAnalyze(!images.isEmpty())
                .capturedZones(capturedZones)
                .build();
    }

    @Transactional
    public SessionAnalyzeResponse analyzeSession(Long userId, Long sessionId, LesionType target) {

        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        List<ScanImage> images = scanImageRepository.findAllByScanSessionId(sessionId);

        if (images.isEmpty()) {
            throw new ScanHandler(ErrorCode.SCAN_IMAGE_NOT_FOUND);
        }

        // 🆕 실제 분석·저장은 AiAnalysisService.analyzeSession() 에 위임한다.
        //    이미지별 AnalysisResult/AnalysisToothArea/AnalysisDetectedIssue 저장,
        //    zone 가중치 기반 세션 점수 계산이 전부 그 안에서 이미 처리된다.
        //    (session.updateStatus(SCANNING/COMPLETED/FAILED) 도 그 메서드가 담당)
        SessionAnalysisResult sessionResult =
                aiAnalysisService.analyzeSession(userId, sessionId, target);

        List<AnalysisResultSummary> summaries = sessionResult.getImageResults().stream()
                .map(r -> AnalysisResultSummary.builder()
                        .analysisResultId(r.getAnalysisResultId())
                        // totalScore(@Deprecated, 항상 null) → zoneScore.
                        .score(r.getZoneScore() != null ? (int) Math.round(r.getZoneScore()) : null)
                        .viewType(r.getViewType())
                        .build())
                .toList();

        // 🆕 zone 가중 평균이 반영된 실제 세션 점수를 그대로 사용한다.
        //    유효 구역이 하나도 없으면 null 이므로 0 으로 폴백한다.
        int averageScore = sessionResult.getSessionScore() != null
                ? (int) Math.round(sessionResult.getSessionScore())
                : 0;

        return SessionAnalyzeResponse.builder()
                .sessionId(sessionId)
                .analysisResultSummaries(summaries)
                .averageScore(averageScore)
                .build();
    }

    // 4. 세션 리포트
    @Transactional(readOnly = true)
    public MeshCoordinateResponse getSessionReport(Long sessionId) {
        List<ScanImage> images = scanImageRepository.findAllByScanSessionId(sessionId);
        if (images.isEmpty()) {
            throw new ScanHandler(ErrorCode.NO_IMAGES_IN_SESSION);
        }

        // 이미지(구역)별 최신 SUCCESS 결과 1건씩만 — 재분석 누적/실패 행을 걸러낸다.
        List<AnalysisResult> results =
                analysisResultRepository.findLatestSuccessBySessionId(sessionId);

        if (results.isEmpty()) {
            throw new ScanHandler(ErrorCode.ANALYSIS_RESULT_NOT_FOUND);
        }

        // averageScore: totalScore(@Deprecated, 항상 null) → zoneScore.
        //   null(무효 구역)은 0 으로 끌어내리지 않고 평균에서 제외한다.
        int avgScore = (int) Math.round(results.stream()
                .map(AnalysisResult::getZoneScore)
                .filter(java.util.Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0));

        // toothSummaries: 치아 상태 정본인 AnalysisToothArea 기준. confidence 는 쓰지 않는다.
        //   FDI 번호별로 병합하며, 여러 구역에 걸친 같은 치아는 areaRatio 최댓값을 취한다.
        Map<Integer, ToothSummary> map = new HashMap<>();
        for (AnalysisResult r : results) {
            for (AnalysisToothArea area : r.getToothAreas()) {
                if (area.getToothNumber() == null) {
                    continue;
                }
                double areaRatio = area.getAreaRatio() != null ? area.getAreaRatio() : 0.0;
                // FastAPI 는 정상 치아에도 lesionType 을 채워 보내므로 areaRatio 로 판단한다.
                boolean hasLesion = areaRatio > 0.0;

                map.merge(
                        area.getToothNumber(),
                        ToothSummary.builder()
                                .toothNumber(area.getToothNumber())
                                .riskScore(areaRatio)
                                .issueCount(hasLesion ? 1 : 0)
                                .build(),
                        (oldV, newV) -> ToothSummary.builder()
                                .toothNumber(oldV.getToothNumber())
                                .riskScore(Math.max(oldV.getRiskScore(), newV.getRiskScore()))
                                .issueCount(oldV.getIssueCount() + newV.getIssueCount())
                                .build()
                );
            }
        }

        return MeshCoordinateResponse.builder()
                .sessionId(sessionId)
                .averageScore(avgScore)
                .toothSummaries(new ArrayList<>(map.values()))
                .build();
    }
}