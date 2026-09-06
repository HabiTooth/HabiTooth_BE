package com.habitooth.backend.domain.ai.dto.fastapi;


import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiResultData {
    private Integer sessionId;
    private Integer totalScore;
    private FastApiSummary summary;
    private List<FastApiToothStatus> toothStatuses;

    /** UV 형광 치태 분석을 돌린 경우에만 채워진다. 미실행 시 빈 배열. */
    private List<FastApiFluorescenceToothStatus> fluorescenceToothStatuses;
}
