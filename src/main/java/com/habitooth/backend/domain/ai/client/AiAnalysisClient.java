package com.habitooth.backend.domain.ai.client;

import com.habitooth.backend.domain.ai.dto.response.*;
import com.habitooth.backend.domain.ai.type.LightType;
import com.habitooth.backend.domain.ai.type.ViewType;
import org.springframework.core.io.Resource;

public interface AiAnalysisClient {

    AiAnalyzeResponse analyze(
            Long scanImageId,
            Resource imageResource,
            String filename,
            ViewType viewType,
            LightType lightType
    );
}
