package com.habitooth.backend.domain.report.dto.response;

import com.habitooth.backend.domain.common.type.JawType;
import com.habitooth.backend.domain.common.type.SurfaceType;
import com.habitooth.backend.domain.common.type.ViewType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
@Schema(description = "리포트 치아 영역 응답 DTO")
public class ReportToothAreaResponse {

    @Schema(description = "치아 영역 ID", example = "1")
    private Integer areaId;

    @Schema(description = "치아 번호 또는 임시 탐지 인덱스", example = "1")
    private Integer toothNumber;

    @Schema(description = "3D 템플릿 region ID", example = "tooth_1")
    private String templateRegionId;

    @Schema(description = "턱 구분 (UPPER/LOWER)")
    private JawType jawType;

    @Schema(description = "치아 표면 구분 (OUTER/INNER)")
    private SurfaceType surfaceType;

    @Schema(description = "촬영 구역", example = "UPPER_CENTER")
    private ViewType viewType;

    @Schema(description = "치아 영역 polygon 좌표")
    private List<ReportPolygonPoint> polygon;
}