package com.habitooth.backend.domain.scan.dto.response;

import com.habitooth.backend.domain.scan.dto.ToothSummary;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class MeshCoordinateResponse {
    private Long sessionId;
    private Integer averageScore;
    private List<ToothSummary> toothSummaries;
}
