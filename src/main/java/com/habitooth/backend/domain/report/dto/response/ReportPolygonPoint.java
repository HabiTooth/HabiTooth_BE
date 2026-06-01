package com.habitooth.backend.domain.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "polygon 좌표 응답 DTO")
public class ReportPolygonPoint {

    @Schema(description = "x 좌표", example = "357")
    private Double x;

    @Schema(description = "y 좌표", example = "106")
    private Double y;
}