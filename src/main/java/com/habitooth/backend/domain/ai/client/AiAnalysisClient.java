package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ViewType;
import org.springframework.core.io.Resource;

public interface AiAnalysisClient {

    AiAnalyzeResponse analyze(
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType
    );

    /**
     * 촬영 직후 경량 화질/구도 판정. DB/스토리지에 아무것도 저장하지 않는다.
     *
     * @param missingTeethCsv 결손치 FDI 번호 CSV(예: "18,28,38,48"). 없으면 null.
     */
    CaptureQualityResponse checkQuality(
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType,
            String missingTeethCsv
    );
}
