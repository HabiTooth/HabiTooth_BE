package com.habitooth.backend.domain.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitooth.backend.domain.ai.client.FastApiAiAnalysisClient;
import com.habitooth.backend.domain.ai.dto.request.AiAnalyzeRequest;
import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.repository.AnalysisDetectedIssueRepository;
import com.habitooth.backend.domain.ai.repository.AnalysisResultRepository;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.common.type.LesionType;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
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

    public AiAnalyzeResponse analyzeSingleImage(Long userId, AiAnalyzeRequest request) {
        Long scanImageId = request.getScanImageId();

        try {
            // 1) 이미지 리소스 가져오기
//            log.info("Fetching image resource for scanImageId={}", scanImageId);
            Resource imageResource = scanImageService.getImageResource(userId, scanImageId);
            String filename = scanImageService.getImageFilename(userId, scanImageId);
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
            analysisResultService.save(userId, scanImageId, response);
//            log.info("AnalysisResult saved for scanImageId={}", scanImageId);

            return response;

        } catch (Exception e) {
            log.error("Error during analyzeSingleImage for scanImageId={}", scanImageId, e);
            throw e; // 필요하면 예외 재던지기
        }
    }

    /**
     * 세션 단위 AI 분석 프로세스를 실행합니다.
     * * @param sessionId 촬영 세션 ID
     * @param target 필터링할 병변 타입 (null 일 경우 전체 분석 진행)
     */
    @Transactional
    public List<AiAnalyzeResponse> analyzeSession(Long userId, Long sessionId, LesionType target) {
        // 1. 세션 존재 여부 확인 및 상태 갱신
        ScanSession session = scanSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ScanHandler(ErrorCode.SESSION_NOT_FOUND));
        // 세션 상태 관리 (SCANNING 상태 진입)
        session.updateStatus(ScanSessionStatus.SCANNING);

        List<ScanImage> scanImages = scanImageRepository.findAllByScanSessionId(sessionId);
        if (scanImages.isEmpty()) {
            throw new ScanHandler(ErrorCode.NO_IMAGES_IN_SESSION);
        }
        List<AiAnalyzeResponse> totalResponses = new ArrayList<>();


        for (ScanImage image : scanImages) {
            try {
                Resource imageResource = scanImageService.getImageResource(userId, image.getId());
                String filename = scanImageService.getImageFilename(userId, image.getId());

                // FastAPI 추론 호출
                AiAnalyzeResponse analyzeResponse = aiAnalysisClient.analyze(
                        image.getId(),
                        imageResource,
                        filename,
                        image.getViewType(),
                        image.getLightType()
                );

                // 🔥 [디버깅용 추가] FastAPI가 리턴한 객체를 JSON 형식으로 정돈해서 콘솔에 출력
                if(image.getId() == 2) {
                    try {
                        String prettyJson = objectMapper.writerWithDefaultPrettyPrinter()
                                .writeValueAsString(analyzeResponse);
                        log.info("\n==================== [FASTAPI RESPONSE START] ====================\n" +
                                        "Image ID: {} (ViewType: {})\n" +
                                        "{}\n" +
                                        "==================== [FASTAPI RESPONSE END] ====================",
                                image.getId(), image.getViewType(), prettyJson);
                    } catch (Exception e) {
                        log.warn("디버깅 JSON 파싱 실패: {}", e.getMessage());
                    }
                }
                // 이슈 리스트가 null로 파싱되는 것을 방지
                List<DetectedIssueResult> sourceIssues = analyzeResponse.getIssues() != null ?
                        analyzeResponse.getIssues() : new ArrayList<>();

                // 실제 DB에 인서트할 타겟 이슈 선별용 리스트 분리
                List<DetectedIssueResult> activeIssues = new ArrayList<>(sourceIssues);

                // Target 병변 필터링 수행 분기
                if (target != null) {
                    activeIssues = sourceIssues.stream()
                            .filter(issue -> issue.getLesionType() == target)
                            .toList();

                    // 필터링된 결과로 재조립
                    analyzeResponse = AiAnalyzeResponse.builder()
                            .scanImageId(analyzeResponse.getScanImageId())
                            .taskId(analyzeResponse.getTaskId())
                            .viewType(analyzeResponse.getViewType())
                            .status(analyzeResponse.getStatus())
                            .teeth(analyzeResponse.getTeeth())
                            .issues(activeIssues) // 필터링 결과 매핑
                            .totalScore(analyzeResponse.getTotalScore())
                            .recommendation(analyzeResponse.getRecommendation())
                            .build();

                }

                // 이미지 가로세로 데이터 기반 정규화 연산 수행
                int imageWidth = image.getWidth() != null ? image.getWidth() : 1920;
                int imageHeight = image.getHeight() != null ? image.getHeight() : 1080;

                normalizeAnalyzeResponseCoordinates(analyzeResponse, imageWidth, imageHeight);

                AnalysisResult analysisResult = AnalysisResult.builder()
                        .scanImage(image) // 연관관계 매핑 (또는 구조에 따라 scanImageId)
                        .analysisStatus(AnalysisStatus.SUCCESS)
                        .viewType(image.getViewType())
                        .aiTaskId(analyzeResponse.getTaskId())
                        .totalScore(analyzeResponse.getTotalScore())
                        .recommendation(analyzeResponse.getRecommendation())
                        .build();

                // 부모 테이블 선제 인서트 및 식별자(ID) 생성 강제 적용
                AnalysisResult savedResult = analysisResultRepository.saveAndFlush(analysisResult);

                log.info("[AI_SAVE_TRACK] Image ID: {} ➔ DB에 인서트될 이슈 개수: {}",
                        image.getId(), activeIssues.size());

//                analysisResultRepository.save(analysisResult);

                for (DetectedIssueResult issueResult : analyzeResponse.getIssues()) {
                    // 주입받은 필드 objectMapper를 명확하게 참조하여 직렬화 수행
                    String polygonJsonStr = this.objectMapper.writeValueAsString(issueResult.getPolygon());

                    AnalysisDetectedIssue detectedIssue = AnalysisDetectedIssue.builder()
                            .analysisResult(savedResult) // 외래키 연동
                            .toothNumber(issueResult.getToothNumber())
                            .templateRegionId(issueResult.getTemplateRegionId())
                            .lesionType(issueResult.getLesionType())
                            .confidence(issueResult.getConfidence())
                            .riskLevel(issueResult.getRiskLevel())
                            .polygonJson(polygonJsonStr) // 정규화된 JSON 배열 문자열 저장
                            .build();


                    analysisDetectedIssueRepository.save(detectedIssue);
                }

                totalResponses.add(analyzeResponse);

            } catch (AiAnalysisHandler e) {
                log.error("이미지 ID {} 분석 단계 오류 발생: {}", image.getId(), e.getErrorCode().getMessage());
                throw e;
            } catch (Exception e) {
                log.error("이미지 ID {} 처리 중 미정의 서버 장애 발생", image.getId(), e);
                throw new AiAnalysisHandler(ErrorCode.AI_SERVER_RESPONSE_ERROR);
            }
        }

        session.updateStatus(ScanSessionStatus.COMPLETED);

        return totalResponses;
    }

    private void normalizeAnalyzeResponseCoordinates(AiAnalyzeResponse response, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new AiAnalysisHandler(ErrorCode.SCAN_IMAGE_FILE_NOT_READABLE);
        }

        // 1. 치아 윤곽 영역 좌표 정규화 보완
        for (ToothAreaResult tooth : response.getTeeth()) {
            List<PolygonPoint> normalizedPoints = tooth.getPolygon().stream()
                    .map(p -> PolygonPoint.builder()
                            .x(Math.round((p.getX() / width) * 1000) / 1000.0)
                            .y(Math.round((p.getY() / height) * 1000) / 1000.0)
                            .build()
                    ).toList();
            tooth.updatePolygon(normalizedPoints); // DTO 내부 setter 혹은 업데이트 메서드가 사전에 구성되어야 함
        }

        // 2. 검출된 병변(치석/치태) 영역 좌표 정규화 보완
        for (DetectedIssueResult issue : response.getIssues()) {
            List<PolygonPoint> normalizedPoints = issue.getPolygon().stream()
                    .map(p -> PolygonPoint.builder()
                            .x(Math.round((p.getX() / width) * 1000) / 1000.0)
                            .y(Math.round((p.getY() / height) * 1000) / 1000.0)
                            .build()
                    ).toList();
            issue.updatePolygon(normalizedPoints); // DTO 내부 업데이트 로직 반영
        }
    }

    /**
     * Three.js 시각화 레이캐스팅 전용 좌표 데이터를 세션 ID 기준으로 조회합니다.
     * @param sessionId 촬영 세션 ID
     * @return 3D 매핑 전용 좌표 데이터 DTO
     */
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

        // 2. viewType별로 데이터를 분류하기 위한 맵 구조 활용
        Map<String, List<MeshCoordinateResponse.IssueData>> GroupedByView = new HashMap<>();

        for (AnalysisDetectedIssue issue : detectionIssues) {
            // DB에 저장되어 있는 정규화된polygon_json 데이터를 바로 객체로 역직렬화
            List<PolygonPoint> polygonPoints = parsePolygonJson(issue.getPolygonJson());

            MeshCoordinateResponse.IssueData issueData = new MeshCoordinateResponse.IssueData(
                    issue.getLesionType(), // CALCULUS 또는 PLAQUE
                    polygonPoints
            );

            // 연관된 AnalysisResult를 통해 해당 이미지의 viewType(ENUM 명칭) 확보
            String viewTypeName = issue.getAnalysisResult().getViewType().name();

            GroupedByView.computeIfAbsent(viewTypeName, k -> new ArrayList<>()).add(issueData);
        }

        // 3. 프론트엔드 응답 포맷에 맞게 MeshData 리스트로 변환
        List<MeshCoordinateResponse.MeshData> meshDataList = GroupedByView.entrySet().stream()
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
