package com.habitooth.backend.domain.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.client.FastApiAiAnalysisClient;
import com.habitooth.backend.domain.ai.dto.request.AiAnalyzeRequest;
import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.repository.AnalysisDetectedIssueRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisToothAreaRepository;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.domain.scan.entity.ScanSession;
import com.habitooth.backend.domain.scan.repository.ScanImageRepository;
import com.habitooth.backend.domain.scan.repository.ScanSessionRepository;
import com.habitooth.backend.domain.scan.service.ScanImageService;
import com.habitooth.backend.global.error.ErrorCode;
import com.habitooth.backend.global.error.handler.AiAnalysisHandler;
import com.habitooth.backend.global.error.handler.ScanHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiAnalysisService {

    private final FastApiAiAnalysisClient aiAnalysisClient;
    private final ScanImageService scanImageService;
    private final ScanSessionRepository scanSessionRepository;
    private final ScanImageRepository scanImageRepository;
    private final AnalysisResultService analysisResultService;
    private final ObjectMapper objectMapper;
    private final AnalysisDetectedIssueRepository analysisDetectedIssueRepository;
    private final AnalysisResultRepository analysisResultRepository;
    private final AnalysisToothAreaRepository analysisToothAreaRepository;

    /**
     * 구역 가중치. 합계 1.00.
     *
     * <p>⚠️ 13구역 분할에 맞춰 재산정한 <b>임시값</b>이다. 기존 9구역 가중치의 악궁별 합
     * (상악 설측 0.29 / 하악 설측 0.36 / 외측 0.35)을 유지하면서, 설측을 5구역으로
     * 쪼갤 때 전치부에 약간 더, 대구치/소구치는 균등 배분했다.
     * 점수체계 문서(§6)에 13구역 확정 가중치가 나오면 그 값으로 교체할 것.
     *
     * <p>⚠️ 임시 위치이기도 하다. oralHealthScore / 노후화 감쇠 / 주간 점수를 구현할 때
     * ScoreService 로 옮기고 여기서는 참조만 할 것.
     */
    private static final Map<ViewType, Double> ZONE_WEIGHTS = Map.ofEntries(
            // 상악 설측 (합 0.29)
            Map.entry(ViewType.UPPER_RIGHT_MOLAR, 0.055),
            Map.entry(ViewType.UPPER_RIGHT_PREMOLAR, 0.055),
            Map.entry(ViewType.UPPER_FRONT, 0.070),
            Map.entry(ViewType.UPPER_LEFT_PREMOLAR, 0.055),
            Map.entry(ViewType.UPPER_LEFT_MOLAR, 0.055),
            // 하악 설측 (합 0.36) — 치석 호발 부위라 기존에도 가중이 높았다
            Map.entry(ViewType.LOWER_RIGHT_MOLAR, 0.065),
            Map.entry(ViewType.LOWER_RIGHT_PREMOLAR, 0.065),
            Map.entry(ViewType.LOWER_FRONT, 0.100),
            Map.entry(ViewType.LOWER_LEFT_PREMOLAR, 0.065),
            Map.entry(ViewType.LOWER_LEFT_MOLAR, 0.065),
            // 외측 (합 0.35) — 기존값 유지
            Map.entry(ViewType.OUTER_RIGHT, 0.11),
            Map.entry(ViewType.OUTER_CENTER, 0.13),
            Map.entry(ViewType.OUTER_LEFT, 0.11)
    );

    // 🆕 toothScore = max(0, 100 - DAMAGE_K × areaRatio). 메모리에 문서화된 값(3.0).
    //    FastAPI가 아직 이 값을 계산해 내려주지 않으므로, areaRatio 만 가지고
    //    Spring 이 직접 계산해 DB 원본(AnalysisToothArea.toothScore)에 채운다.
    //    DAMAGE_K 를 실데이터로 재튜닝할 때는 이 상수만 고치면 된다.
    private static final double DAMAGE_K = 3.0;

    /** 구역 점수를 신뢰하려면 채점 대상 치아가 최소 이 개수는 있어야 한다. */
    private static final int MIN_VALID_TEETH = 3;

    // 🆕 scoreVersion 은 AI 가 알려주는 값이 아니라 Spring 쪽 점수 스키마 버전이다.
    //    FastAPI 응답에 해당 필드가 없어졌으므로 여기서 직접 관리한다.
    private static final String SCORE_VERSION = "v2.1";

    public AiAnalyzeResponse analyzeSingleImage(Long userId, AiAnalyzeRequest request) {
        Long scanImageId = request.getScanImageId();

        try {
            Resource imageResource = scanImageService.getImageResource(userId, scanImageId);
            String filename = scanImageService.getImageFilename(userId, scanImageId);

            log.info("Calling AI client for scanImageId={}, viewType={}, lightType={}",
                    scanImageId, request.getViewType(), request.getLightType());

            AiAnalyzeResponse response = aiAnalysisClient.analyze(
                    scanImageId,
                    imageResource,
                    filename,
                    request.getViewType(),
                    request.getLightType()
            );

            // 저장된 엔티티를 정본으로 삼아, 응답 DTO 에 구역 점수 필드를 되채운다.
            // (FastAPI 는 zoneScore/zoneValid/scoreVersion 를 주지 않으므로 Spring 이 계산·소유한다)
            AnalysisResult saved = analysisResultService.save(userId, scanImageId, response);

            return response.toBuilder()
                    .analysisResultId(saved.getId())
                    .zoneScore(saved.getZoneScore())
                    .zoneValid(saved.getZoneValid())
                    .detectedToothCount(saved.getDetectedToothCount())
                    .scoreVersion(saved.getScoreVersion())
                    .build();

        } catch (Exception e) {
            log.error("Error during analyzeSingleImage for scanImageId={}", scanImageId, e);
            throw e;
        }
    }

    /**
     * 세션 단위 AI 분석.
     *
     * @param target 필터링할 병변 타입 (null 이면 전체)
     *               ⚠️ 이 필터는 issues(원시 병변 목록)에만 적용된다.
     *               teeth/toothStatuses/totalScore 는 FastAPI 가 모든 병변 타입을
     *               포함해 계산한 값이라, target 을 걸면 "점수는 치태 포함, 목록은
     *               치석만"인 불일치가 생긴다. 치태 모델 도입 시 이 필터를 FastAPI
     *               로 내리거나 제거할 것.
     * @return 이미지별 결과 + zone 가중 평균 세션 점수를 함께 담은 결과.
     *         🆕 기존엔 List&lt;AiAnalyzeResponse&gt; 만 반환해 세션 점수
     *         (computeSessionScore) 가 메서드 내부 로그로만 남고 호출부로 전달되지
     *         않았다 — ScanSessionService 가 zone 가중치 없는 단순 평균을 따로
     *         계산해야 했던 이유. 이제 계산된 값을 그대로 실어 보낸다.
     */
    @Transactional
    public SessionAnalysisResult analyzeSession(Long userId, Long sessionId, LesionType target) {
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));

        session.updateStatus(ScanSessionStatus.SCANNING);

        List<ScanImage> scanImages = scanImageRepository.findAllByScanSessionId(sessionId);
        if (scanImages.isEmpty()) {
            throw new ScanHandler(ErrorCode.NO_IMAGES_IN_SESSION);
        }

        List<AiAnalyzeResponse> totalResponses = new ArrayList<>();
        Map<ViewType, Double> zoneScores = new LinkedHashMap<>();
        List<ViewType> invalidZones = new ArrayList<>();
        int failedCount = 0;

        for (ScanImage image : scanImages) {
            try {
                Resource imageResource = scanImageService.getImageResource(userId, image.getId());
                String filename = scanImageService.getImageFilename(userId, image.getId());

                AiAnalyzeResponse analyzeResponse = aiAnalysisClient.analyze(
                        image.getId(),
                        imageResource,
                        filename,
                        image.getViewType(),
                        image.getLightType()
                );

                List<DetectedIssueResult> sourceIssues = analyzeResponse.getIssues() != null
                        ? analyzeResponse.getIssues()
                        : new ArrayList<>();

                List<DetectedIssueResult> activeIssues = new ArrayList<>(sourceIssues);

                if (target != null) {
                    activeIssues = sourceIssues.stream()
                            .filter(issue -> issue.getLesionType() == target)
                            .toList();

                    // ⚠️ target 필터는 issues(원시 병변 목록)에만 적용한다.
                    //    toBuilder() 로 issues 만 갈아끼워 나머지 필드(zoneScore/toothStatuses/
                    //    totalCalculusRatio/scoreVersion 등)가 절대 유실되지 않게 한다.
                    //    (기존엔 builder() 로 새로 만들면서 새 점수 필드가 통째로 날아갔다)
                    analyzeResponse = analyzeResponse.toBuilder()
                            .issues(activeIssues)
                            .build();
                }

                int imageWidth = image.getWidth() != null ? image.getWidth() : 1920;
                int imageHeight = image.getHeight() != null ? image.getHeight() : 1080;

                normalizeIssuePolygons(analyzeResponse, imageWidth, imageHeight);

                // FastAPI 는 구역 점수를 주지 않는다(report.totalScore 는 항상 null).
                //   그래서 Spring 이 치아별 toothScore 로부터 직접 계산한다.
                //   유효 치아 3개 미만이면 null → 그 구역은 무효로 본다.
                //   ⚠️ zoneValid 는 아직 "zoneScore != null" 과 동치다. 13구역 완주 여부 등
                //      dataConfidence 지표가 생기면 ScoreService 로 옮겨 재정의할 것.
                Double zoneScoreValue = computeZoneScore(analyzeResponse.getToothStatuses());
                boolean zoneValid = zoneScoreValue != null;

                AnalysisResult savedResult = analysisResultRepository.saveAndFlush(
                        AnalysisResult.builder()
                                .scanImage(image)
                                .analysisStatus(AnalysisStatus.SUCCESS)
                                .viewType(image.getViewType())
                                .aiTaskId(analyzeResponse.getTaskId())
                                .zoneScore(zoneScoreValue)
                                .zoneValid(zoneValid)
                                .detectedToothCount(analyzeResponse.getDetectedToothCount())
                                .scoreVersion(SCORE_VERSION)
                                // 🆕 FastAPI report.summary 값을 그대로 영속화 — 이전에는
                                //    로그로만 찍고 버려져서, 나중에 히스토리 조회 시 매번
                                //    AnalysisToothArea 자식들을 다시 집계해야 했다.
                                .totalCalculusRatio(analyzeResponse.getTotalCalculusRatio())
                                .totalPlaqueRatio(analyzeResponse.getTotalPlaqueRatio())
                                .recommendation(analyzeResponse.getRecommendation())
                                .build()
                );

                // 저장된 PK + Spring 이 계산한 구역 점수 필드를 응답 DTO 에 되채운다.
                //   ⛔ 이 되채움이 빠져 있어서 POST /analyze 응답의
                //      zoneScore/zoneValid/scoreVersion 이 전부 null 로 나갔다.
                analyzeResponse = analyzeResponse.toBuilder()
                        .analysisResultId(savedResult.getId())
                        .zoneScore(zoneScoreValue)
                        .zoneValid(zoneValid)
                        .scoreVersion(SCORE_VERSION)
                        .build();

                // ★ 치아 단위 결과 저장.
                //   v1 은 이 저장이 아예 빠져 있어 areaRatio/toothScore 가 DB 에 남지 않았다.
                //   DAMAGE_K 를 실데이터로 튜닝하거나 과거 점수를 소급 재계산하려면
                //   이 테이블이 원본이 되어야 한다.
                //   🆕 getTeeth() 는 원본 폴리곤 목록(ToothAreaResult, 위험도 정보 없음)이라
                //   타입이 안 맞았다. 위험도가 실려있는 toothStatuses 를 넘겨야 한다.
                saveToothStatuses(savedResult, analyzeResponse.getToothStatuses());

                saveDetectedIssues(savedResult, analyzeResponse.getIssues());

                if (zoneScoreValue != null) {
                    zoneScores.put(image.getViewType(), zoneScoreValue);
                } else {
                    invalidZones.add(image.getViewType());
                }

                log.info("[AI_SAVE] imageId={} zone={} zoneScore={} teeth={} issues={}",
                        image.getId(), image.getViewType(), zoneScoreValue,
                        analyzeResponse.getTeeth().size(), analyzeResponse.getIssues().size());

                totalResponses.add(analyzeResponse);

            } catch (Exception e) {
                // 이미지 1장의 실패가 세션 전체를 죽이지 않도록 격리한다.
                // 9장 중 1장이 흐릿해서 전부 날아가면 사용자는 처음부터 다시 찍어야 한다.
                failedCount++;
                invalidZones.add(image.getViewType());
                log.error("이미지 ID {} (zone={}) 분석 실패 — 건너뜀", image.getId(), image.getViewType(), e);

                analysisResultRepository.save(
                        AnalysisResult.builder()
                                .scanImage(image)
                                .analysisStatus(AnalysisStatus.FAILED)
                                .viewType(image.getViewType())
                                .build()
                );
            }
        }

        // 모든 이미지가 실패했다면 세션 자체를 실패로 본다.
        if (failedCount == scanImages.size()) {
            session.updateStatus(ScanSessionStatus.FAILED);
            throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
        }

        Double sessionScore = computeSessionScore(zoneScores);

        log.info("[SESSION_SCORE] sessionId={} 유효구역={}/{} sessionScore={} 무효구역={}",
                sessionId, zoneScores.size(), scanImages.size(), sessionScore, invalidZones);

        // TODO(v2.1): ScanSession 에 capture_mode / session_score / oral_health_score /
        //   data_confidence 컬럼을 추가한 뒤 아래를 활성화할 것.
        //   oralHealthScore 는 이 세션만으로 구할 수 없다. 사용자의 "구역별 최신 측정치"를
        //   analysis_result(view_type, created_at) 파생 쿼리로 모아 노후화 감쇠를 적용해야 한다.
        //
        //   session.updateScores(sessionScore,
        //           scoreService.computeOralHealthScore(userId),
        //           scoreService.computeDataConfidence(userId));

        session.updateStatus(ScanSessionStatus.COMPLETED);

        return SessionAnalysisResult.builder()
                .imageResults(totalResponses)
                .sessionScore(sessionScore)
                .validZoneCount(zoneScores.size())
                .totalZoneCount(scanImages.size())
                .invalidZones(invalidZones)
                .failedCount(failedCount)
                .build();
    }

    // ==================================================================
    // 저장
    // ==================================================================

    private void saveToothStatuses(AnalysisResult result, List<ToothStatusResult> teeth) {
        if (teeth == null || teeth.isEmpty()) {
            return;
        }

        for (ToothStatusResult tooth : teeth) {
            analysisToothAreaRepository.save(
                    AnalysisToothArea.builder()
                            .analysisResult(result)
                            .toothNumber(tooth.getToothNumber())
                            .templateRegionId(tooth.getTemplateRegionId())
                            .lesionType(tooth.getLesionType())
                            .areaRatio(tooth.getAreaRatio())
                            // 🆕 FastAPI 가 아직 안 주는 값이라 Spring 이 areaRatio 로
                            //    직접 계산한다. FastAPI 가 나중에 이 값을 계산해 내려주게
                            //    되면 tooth.getToothScore() 로 되돌리면 된다.
                            .toothScore(computeToothScore(tooth.getAreaRatio()))
                            .riskLevel(tooth.getRiskLevel())
                            .build()
            );
        }
    }

    /**
     * toothScore = max(0, 100 - DAMAGE_K × areaRatio).
     * areaRatio 가 없으면(병변 없는 치아) 만점(100)으로 본다.
     */
    private Double computeToothScore(Double areaRatio) {
        if (areaRatio == null) {
            return 100.0;
        }
        return Math.max(0.0, 100.0 - DAMAGE_K * areaRatio);
    }

    /**
     * 구역 점수 = 0.7 × 치아 평균 toothScore + 0.3 × 최저 치아 toothScore.
     *
     * <p>FastAPI 는 구역 단위 점수를 주지 않으므로 Spring 이 치아별 점수에서 합성한다.
     * 최저점에 가중을 둬서 "한 치아만 심하게 나빠도 구역 점수가 끌려 내려가도록" 한다.
     * 채점에 쓸 치아가 {@value #MIN_VALID_TEETH}개 미만이면 신뢰할 수 없으므로 null.
     */
    private Double computeZoneScore(List<ToothStatusResult> toothStatuses) {
        if (toothStatuses == null || toothStatuses.size() < MIN_VALID_TEETH) {
            return null;
        }

        double[] scores = toothStatuses.stream()
                .mapToDouble(t -> computeToothScore(t.getAreaRatio()))
                .toArray();

        double avg = java.util.Arrays.stream(scores).average().orElse(0.0);
        double min = java.util.Arrays.stream(scores).min().orElse(0.0);

        return Math.round((0.7 * avg + 0.3 * min) * 10) / 10.0;
    }

    private void saveDetectedIssues(AnalysisResult result, List<DetectedIssueResult> issues) {
        if (issues == null || issues.isEmpty()) {
            return;
        }

        for (DetectedIssueResult issue : issues) {
            String polygonJson;
            try {
                polygonJson = objectMapper.writeValueAsString(issue.getPolygon());
            } catch (Exception e) {
                log.warn("polygon 직렬화 실패 toothNumber={}", issue.getToothNumber(), e);
                polygonJson = "[]";
            }

            analysisDetectedIssueRepository.save(
                    AnalysisDetectedIssue.builder()
                            .analysisResult(result)
                            .toothNumber(issue.getToothNumber())
                            .templateRegionId(issue.getTemplateRegionId())
                            .lesionType(issue.getLesionType())
                            .confidence(issue.getConfidence())
                            // riskLevel 은 치아 단위 지표로 이관되어 여기서는 채우지 않는다.
                            .polygonJson(polygonJson)
                            .build()
            );
        }
    }

    // ==================================================================
    // 점수 집계
    // ==================================================================

    /**
     * 세션 점수 = 촬영한 구역 안에서만 정규화한 가중 평균.
     *
     * <p>촬영 구역 집합 안에서 정규화하므로 정밀(설측 10구역)/간단(외측 3구역) 모두
     * 0~100 스케일이 된다.
     * 다만 이 값은 <b>"이번에 찍은 구역이 어땠는가"</b>일 뿐 전체 구강 상태가 아니다.
     * 프론트에는 반드시 구역 수를 병기해 노출할 것 —
     * 간단 88점이 정밀 82점보다 좋다는 오해를 막기 위함이다.
     */
    private Double computeSessionScore(Map<ViewType, Double> zoneScores) {
        if (zoneScores.isEmpty()) {
            return null;
        }

        double weightSum = 0.0;
        double weighted = 0.0;

        for (Map.Entry<ViewType, Double> entry : zoneScores.entrySet()) {
            double w = ZONE_WEIGHTS.getOrDefault(entry.getKey(), 0.0);
            weightSum += w;
            weighted += w * entry.getValue();
        }

        if (weightSum <= 0.0) {
            return null;
        }

        return Math.round(weighted / weightSum * 10) / 10.0;
    }

    // ==================================================================
    // 좌표 정규화
    // ==================================================================

    /**
     * 병변 polygon 을 0~1 로 정규화한다.
     *
     * <p>치아 polygon 정규화는 제거됐다. 프론트가 치아별 비율 색상 방식으로 바뀌면서
     * ToothStatusResult 에 polygon 이 없어졌기 때문.
     */
    private void normalizeIssuePolygons(AiAnalyzeResponse response, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_READABLE);
        }

        if (response.getIssues() == null) {
            return;
        }

        for (DetectedIssueResult issue : response.getIssues()) {
            if (issue.getPolygon() == null || issue.getPolygon().isEmpty()) {
                continue;
            }

            List<PolygonPoint> normalized = issue.getPolygon().stream()
                    .map(p -> PolygonPoint.builder()
                            .x(Math.round((p.getX() / width) * 1000) / 1000.0)
                            .y(Math.round((p.getY() / height) * 1000) / 1000.0)
                            .build())
                    .toList();

            issue.updatePolygon(normalized);
        }
    }

    // ==================================================================
    // 조회
    // ==================================================================

    @Transactional(readOnly = true)
    public MeshCoordinateResponse getMeshCoordinates(Long userId, Long sessionId) {
        // 0. 세션 존재 여부 및 소유권 확인
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));
        if (!session.getUserId().equals(userId)) {
            throw new AiAnalysisHandler(ErrorCode.FORBIDDEN);
        }

        // 1. 세션에 해당하는 모든 이슈 데이터를 한 번에 가져옴
        List<AnalysisDetectedIssue> detectionIssues = analysisDetectedIssueRepository.findAllBySessionId(sessionId);
        if (detectionIssues.isEmpty()) {
            throw new AiAnalysisHandler(ErrorCode.AI_REPORT_RESULT_EMPTY);
        }

        Map<String, List<MeshCoordinateResponse.IssueData>> groupedByView = new HashMap<>();

        for (AnalysisDetectedIssue issue : detectionIssues) {
            List<PolygonPoint> polygonPoints = parsePolygonJson(issue.getPolygonJson());

            MeshCoordinateResponse.IssueData issueData = new MeshCoordinateResponse.IssueData(
                    issue.getLesionType(),
                    polygonPoints
            );

            String viewTypeName = issue.getAnalysisResult().getViewType().name();
            groupedByView.computeIfAbsent(viewTypeName, k -> new ArrayList<>()).add(issueData);
        }

        List<MeshCoordinateResponse.MeshData> meshDataList = groupedByView.entrySet().stream()
                .map(entry -> new MeshCoordinateResponse.MeshData(entry.getKey(), entry.getValue()))
                .toList();

        return new MeshCoordinateResponse(sessionId, meshDataList);
    }

    private List<PolygonPoint> parsePolygonJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<PolygonPoint>>() {});
        } catch (Exception e) {
            log.error("Polygon JSON 파싱 실패", e);
            return List.of();
        }
    }
}