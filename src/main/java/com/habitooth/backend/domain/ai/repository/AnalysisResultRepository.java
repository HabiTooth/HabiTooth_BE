package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, Long> {

    Optional<AnalysisResult> findTopByScanImageIdOrderByCreatedAtDesc(Long scanImageId);

    List<AnalysisResult> findAllByScanImage_Id(Long scanImageId);

    List<AnalysisResult> findAllByScanImage_IdIn(List<Long> imageIds);

    Optional<AnalysisResult> findTopByScanImage_IdOrderByCreatedAtDesc(Long scanImageId);
}