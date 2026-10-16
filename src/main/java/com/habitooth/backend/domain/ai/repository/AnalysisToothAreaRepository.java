package com.habitooth.backend.domain.ai.repository;

import com.habitooth.backend.domain.ai.entity.AnalysisToothArea;
import com.habitooth.backend.domain.ai.type.AnalysisStatus;
import com.habitooth.backend.domain.common.type.LightType;
import com.habitooth.backend.domain.common.type.ScanSessionStatus;
import com.habitooth.backend.domain.common.type.ViewType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface AnalysisToothAreaRepository extends JpaRepository<AnalysisToothArea, Long> {

    /**
     * 치아 면적비 추이용: 사용자의 COMPLETED 세션 전체에서 특정 치아(FDI)의 상태를 세션 최신순으로 반환한다.
     *
     * <p>표면은 촬영 구역({@code viewTypes}, 설측 10구역 또는 외측 3구역)으로, 병변은 촬영 광원
     * ({@code lightType}, 백색광=치석 / UV=치태)으로 고른다. 이미지별 최신 SUCCESS 결과만 쓰며,
     * 같은 표면의 두 구역에 걸친 치아는 세션당 행이 2개 나올 수 있다(호출 쪽에서 병합).
     * 세션 날짜를 바로 읽을 수 있게 AnalysisResult → ScanImage → ScanSession 까지 fetch join 한다.
     */
    default List<AnalysisToothArea> findLatestSuccessByUserIdAndTooth(
            Long userId, int toothNumber, Collection<ViewType> viewTypes, LightType lightType
    ) {
        return findLatestByUserIdAndToothAndStatus(
                userId, toothNumber, viewTypes, lightType, ScanSessionStatus.COMPLETED, AnalysisStatus.SUCCESS);
    }

    @Query("""
            SELECT ta
            FROM AnalysisToothArea ta
            JOIN FETCH ta.analysisResult ar
            JOIN FETCH ar.scanImage si
            JOIN FETCH si.scanSession s
            WHERE s.userId = :userId
              AND s.status = :sessionStatus
              AND s.deletedAt IS NULL
              AND ta.toothNumber = :toothNumber
              AND ar.viewType IN :viewTypes
              AND si.lightType = :lightType
              AND ar.analysisStatus = :status
              AND ar.id = (
                  SELECT MAX(ar2.id)
                  FROM AnalysisResult ar2
                  WHERE ar2.scanImage.id = ar.scanImage.id
                    AND ar2.analysisStatus = :status
              )
            ORDER BY s.startedAt DESC, ar.id DESC
            """)
    List<AnalysisToothArea> findLatestByUserIdAndToothAndStatus(
            @Param("userId") Long userId,
            @Param("toothNumber") int toothNumber,
            @Param("viewTypes") Collection<ViewType> viewTypes,
            @Param("lightType") LightType lightType,
            @Param("sessionStatus") ScanSessionStatus sessionStatus,
            @Param("status") AnalysisStatus status
    );
}
