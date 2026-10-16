package com.habitooth.backend.domain.ai.dto.fastapi;


import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FastApiResultData {
    private Integer sessionId;
    /** 백색광(calculus 실행) task 의 구역 점수. UV 전용 task 는 null — 치태 점수는 Spring 이 계산한다. */
    private Double zoneScore;
    @JsonProperty("zoneValid")
    private Boolean zoneValid;
    private Integer detectedToothCount;
    private String scoreVersion;
    private FastApiSummary summary;
    private List<FastApiToothStatus> toothStatuses;

    /** UV 형광 치태 분석을 돌린 경우에만 채워진다. 미실행 시 빈 배열. */
    private List<FastApiFluorescenceToothStatus> fluorescenceToothStatuses;

    /** include_overlay=true 로 요청했을 때만 채워지는 사용자용 오버레이(result.overlay). 구버전 FastAPI 는 null. */
    private FastApiOverlay overlay;

    /** 시연용으로 FastAPI 서버에 저장한 결과 폴더 경로. 로그에만 남기고 저장하지 않는다. */
    private String demoOutputDir;
}
