package com.habitooth.backend.domain.ai.dto.response;

import com.habitooth.backend.domain.common.type.LesionType;
import lombok.AllArgsConstructor;
import lombok.Getter;
import java.util.List;

@Getter
@AllArgsConstructor
public class MeshCoordinateResponse {
    private Long sessionId;
    private List<MeshData> meshData;

    @Getter
    @AllArgsConstructor
    public static class MeshData {
        private String viewType; // FE Three.js 카메라 위치 셋팅 Key (예: UPPER_RIGHT_MOLAR)
        private List<IssueData> issues;
    }

    @Getter
    @AllArgsConstructor
    public static class IssueData {
        private LesionType lesionType; // CALCULUS, PLAQUE
        private Integer toothNumber; // FDI 번호. 치아에 매핑되지 않은 병변(치석)은 null
        private List<PolygonPoint> polygon; // 정규화 좌표 리스트
    }
}