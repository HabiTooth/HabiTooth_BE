package com.habitooth.backend.domain.ai.entity;

import com.habitooth.backend.global.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class AnalysisToothArea extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "analysis_tooth_area_id")
    private Long id;

    @Setter
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "analysis_result_id", nullable = false)
    private AnalysisResult analysisResult;

    private Integer areaId;

    private Integer toothNumber;

    @Column(length = 100)
    private String templateRegionId;

    @Column(columnDefinition = "LONGTEXT", nullable = false)
    private String polygonJson;
}