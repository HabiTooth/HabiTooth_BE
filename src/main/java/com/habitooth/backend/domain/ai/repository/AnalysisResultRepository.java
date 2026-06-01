package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, Long> {

    Optional<AnalysisResult> findTopByScanImageIdOrderByCreatedAtDesc(Long scanImageId);
}