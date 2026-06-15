package com.habitooth.backend.domain.ai.entity;

import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import com.habitooth.backend.domain.scan.entity.ScanImage;
import com.habitooth.backend.global.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class AnalysisResult extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "analysis_result_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "scan_image_id", nullable = false)
    private ScanImage scanImage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private AnalysisStatus analysisStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ViewType viewType;

    @Column(length = 100)
    private String aiTaskId;

    private Integer totalScore;

    @Column(columnDefinition = "TEXT")
    private String recommendation;

    @Builder.Default
    @OneToMany(mappedBy = "analysisResult", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<AnalysisToothArea> toothAreas = new ArrayList<>();

    @Builder.Default
    @OneToMany(mappedBy = "analysisResult", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<AnalysisDetectedIssue> detectedIssues = new ArrayList<>();

    public void addToothArea(AnalysisToothArea toothArea) {
        this.toothAreas.add(toothArea);
        toothArea.setAnalysisResult(this);
    }

    public void addDetectedIssue(AnalysisDetectedIssue detectedIssue) {
        this.detectedIssues.add(detectedIssue);
        detectedIssue.setAnalysisResult(this);
    }
}