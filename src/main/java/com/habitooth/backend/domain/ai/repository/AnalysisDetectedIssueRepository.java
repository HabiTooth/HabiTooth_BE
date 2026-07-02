package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisDetectedIssue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface AnalysisDetectedIssueRepository extends JpaRepository<AnalysisDetectedIssue, Long> {

    // 세션 ID에 속한 이미지들의 모든 분석 이슈 데이터를 한방에 조회 (Fetch Join)
    @Query("SELECT adi FROM AnalysisDetectedIssue adi " +
            "JOIN FETCH adi.analysisResult ar " +
            "JOIN ar.scanImage si " +
            "WHERE si.scanSession.id = :sessionId")
    List<AnalysisDetectedIssue> findAllBySessionId(@Param("sessionId") Long sessionId);
}