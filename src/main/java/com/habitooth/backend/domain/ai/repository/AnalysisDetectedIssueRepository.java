package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnalysisDetectedIssueRepository extends JpaRepository<AnalysisDetectedIssue, Long> {
}