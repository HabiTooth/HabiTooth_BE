package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import org.springframework.core.io.Resource;

public interface AiAnalysisClient {

    /**
     * @param missingTeethCsv 결손치 FDI 번호 CSV(예: "18,28"). 없으면 null.
     * @param demoMode        시연용 계정 여부. true 면 demo_mode=true 를 보내 FastAPI 가 구강 모형 데이터용 분석을 탄다.
     * @return FastAPI taskId
     */
    String initTask(String missingTeethCsv, boolean demoMode);

    /** 백색광: preprocess → tooth-area → calculus → report → result(geometry 포함). */
    AiAnalyzeResponse analyzeWhite(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId
    );

 
    AiAnalyzeResponse analyzeUv(
            String taskId,
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            Long sessionId,
            String calculusTaskId
    );

    void cleanupTask(String taskId);

    /**
     * 촬영 직후 경량 화질/구도 판정. DB/스토리지에 아무것도 저장하지 않는다.
     *
     * @param missingTeethCsv 결손치 FDI 번호 CSV(예: "18,28,38,48"). 없으면 null.
     * @param demoMode        시연용 계정 여부. true 면 demo_mode=true 를 보내 구강 모형 기준으로 품질을 판정한다.
     */
    CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv,
            boolean demoMode
    );
}
