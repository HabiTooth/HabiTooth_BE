package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisResult;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, Long> {

    Optional<AnalysisResult> findTopByScanImageIdOrderByCreatedAtDesc(Long scanImageId);

    List<AnalysisResult> findAllByScanImage_Id(Long scanImageId);

    List<AnalysisResult> findAllByScanImage_IdIn(List<Long> imageIds);

    Optional<AnalysisResult> findTopByScanImage_IdOrderByCreatedAtDesc(Long scanImageId);

    /**
     * 세션에 속한 각 촬영 이미지(구역)별로 <b>가장 최근에 성공한</b> 분석 결과 1건씩만 반환한다.
     *
     * <p>같은 이미지를 여러 번 분석하면 AnalysisResult 가 계속 쌓이는데, report/dashboard/
     * history/LLM 은 "지금 상태"만 필요하므로 최신 SUCCESS 만 골라야 한다. 예전에는 전체를
     * 평균 내면서 과거·실패(zoneScore=null) 행이 섞여 평균이 0 으로 주저앉았다.
     *
     * <p>점수 집계({@code ScoreCalculator.combineZoneScores})가 행마다 촬영 광원을 봐야 해서
     * ScanImage 를 fetch join 으로 함께 로딩한다.
     */
    default List<AnalysisResult> findLatestSuccessBySessionId(Long sessionId) {
        return findLatestBySessionIdAndStatus(sessionId, AnalysisStatus.SUCCESS);
    }

    @Query("""
            SELECT ar
            FROM AnalysisResult ar
            JOIN FETCH ar.scanImage si
            WHERE si.scanSession.id = :sessionId
              AND ar.analysisStatus = :status
              AND ar.id = (
                  SELECT MAX(ar2.id)
                  FROM AnalysisResult ar2
                  WHERE ar2.scanImage.id = ar.scanImage.id
                    AND ar2.analysisStatus = :status
              )
            """)
    List<AnalysisResult> findLatestBySessionIdAndStatus(
            @Param("sessionId") Long sessionId,
            @Param("status") AnalysisStatus status
    );
}