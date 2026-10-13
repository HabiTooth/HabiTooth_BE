-- =====================================================================
-- 특정 세션의 치석 검출 결과를 사람이 지정한 영역으로 교체한다 (데모/검증용)
--
-- ⚠️ polygon_json 은 픽셀 좌표가 아니라 0~1 정규화 좌표다.
--    Spring 이 저장할 때 x/이미지너비, y/이미지높이 로 나눠 소수 3자리로 반올림한다
--    (AiAnalysisService.normalizeIssuePolygons). 아래 값은 640x480 기준으로 변환해 뒀다.
--
-- 실행: mysql -u <user> -p habitooth < scripts/mock/replace_calculus_issues.sql
-- =====================================================================

SET @session_id = 126;
SET @view_type  = 'LOWER_FRONT';   -- 교체할 구역. 아래 1) 조회 결과를 보고 채운다.

-- ---------------------------------------------------------------------
-- 1) 대상 확인 — 세션의 이미지와 최신 분석 결과를 먼저 본다.
--    이미지 크기가 640x480 이 아니면 아래 정규화 좌표를 다시 계산해야 한다.
-- ---------------------------------------------------------------------
SELECT si.image_id, si.view_type, si.light_type, si.width, si.height,
       ar.analysis_result_id, ar.analysis_status, ar.zone_score,
       ar.total_calculus_ratio, ar.total_plaque_ratio,
       (SELECT COUNT(*) FROM analysis_detected_issue d
         WHERE d.analysis_result_id = ar.analysis_result_id) AS issue_count
FROM scan_image si
LEFT JOIN analysis_result ar ON ar.scan_image_id = si.image_id
WHERE si.session_id = @session_id
ORDER BY si.image_id, ar.analysis_result_id;

-- ---------------------------------------------------------------------
-- 2) 교체 대상 analysis_result 확정 — 해당 구역 "백색광 이미지"의 가장 최근 성공 1건.
--
--    ⚠️ light_type 조건이 반드시 필요하다. 한 구역은 백색광·UV 두 장으로 찍히고
--       분석 결과도 이미지마다 따로 생긴다. 광원을 안 거르면 UV(치태) 결과 행에
--       치석이 붙는다 — 분석 파이프라인상 있을 수 없는 조합이라, 재분석 한 번이면
--       조용히 사라지고 그때까지 화면에는 엉뚱한 구역 점수가 나온다.
--    ⚠️ 조회 API 는 이미지별 최신 SUCCESS 만 보므로 반드시 최신 행에 넣어야 화면에 뜬다.
-- ---------------------------------------------------------------------
SET @ar_id = (
    SELECT MAX(ar.analysis_result_id)
    FROM analysis_result ar
    JOIN scan_image si ON si.image_id = ar.scan_image_id
    WHERE si.session_id = @session_id
      AND si.view_type = @view_type
      AND si.light_type = 'WHITE_LIGHT'   -- 치석은 백색광 이미지에서만 검출된다
      AND ar.analysis_status = 'SUCCESS'
);

SELECT @ar_id AS target_analysis_result_id;   -- NULL 이면 여기서 멈출 것

-- ---------------------------------------------------------------------
-- 3) 기존 치석 검출 삭제 + 새 영역 삽입
--    confidence 는 사람이 지정한 영역이라 모델 신뢰도가 없다 → NULL.
--    (NULL 허용은 마이그레이션 V19 이후. 그 전 스키마면 0.99 등으로 채울 것)
--    tooth_number 는 지정값이 없어 NULL. 3D 메시 표시는 lesion_type + polygon 만 쓴다.
-- ---------------------------------------------------------------------
START TRANSACTION;

DELETE FROM analysis_detected_issue
WHERE analysis_result_id = @ar_id
  AND lesion_type = 'CALCULUS';

INSERT INTO analysis_detected_issue
    (analysis_result_id, tooth_number, template_region_id, lesion_type,
     confidence, polygon_json, created_at, updated_at)
VALUES
    -- issue 2 (areaPx 2442) — 폴리곤 19점, 실제 면적 2335px 로 값이 서로 맞는다.
    (@ar_id, NULL, NULL, 'CALCULUS', NULL,
     '[{"x": 0.705, "y": 0.575}, {"x": 0.708, "y": 0.575}, {"x": 0.709, "y": 0.602}, {"x": 0.717, "y": 0.633}, {"x": 0.717, "y": 0.685}, {"x": 0.711, "y": 0.729}, {"x": 0.695, "y": 0.769}, {"x": 0.686, "y": 0.754}, {"x": 0.666, "y": 0.696}, {"x": 0.664, "y": 0.669}, {"x": 0.659, "y": 0.66}, {"x": 0.659, "y": 0.644}, {"x": 0.652, "y": 0.61}, {"x": 0.655, "y": 0.581}, {"x": 0.658, "y": 0.581}, {"x": 0.664, "y": 0.596}, {"x": 0.688, "y": 0.625}, {"x": 0.691, "y": 0.608}, {"x": 0.705, "y": 0.577}]',
     NOW(), NOW());

    -- ⚠️ issue 1(areaPx 4538), issue 3(areaPx 1017)은 폴리곤이 2점뿐이라 면적이 0이다.
    --    좌표 목록이 잘린 것으로 보여 넣지 않았다. 전체 좌표를 받으면 아래 형식으로 추가할 것.
    -- (@ar_id, NULL, NULL, 'CALCULUS', NULL, '[{"x": ..., "y": ...}, ...]', NOW(), NOW()),

COMMIT;

-- ---------------------------------------------------------------------
-- 4) 검증
-- ---------------------------------------------------------------------
SELECT analysis_detected_issue_id, lesion_type, confidence,
       JSON_LENGTH(polygon_json) AS points,
       LEFT(polygon_json, 80) AS polygon_head
FROM analysis_detected_issue
WHERE analysis_result_id = @ar_id
ORDER BY analysis_detected_issue_id;


-- =====================================================================
-- [선택] 점수·위험도까지 새 데이터에 맞추기
--
-- 3)까지만 하면 3D 메시에 그려지는 영역만 바뀌고, 히스토리의 calculusRiskLevel
-- 과 점수는 예전 값 그대로다. 그 값들은 analysis_tooth_area(치아 단위 집계)에서
-- 나오기 때문이다.
--
-- 새 영역의 areaRatio 를 계산하려면 "치아 전체 면적"이 필요한데 제공된 JSON 의
-- toothAreaPx 가 null 이라 계산할 수 없다. 보여주고 싶은 비율을 직접 정해야 한다.
-- 예: 치아 면적 대비 12.5% 로 두고 싶다면 (tooth_score = 100 - 3.0 × 12.5 = 62.5,
--     riskLevel 임계값 20/10/5/2 → HIGH)
-- =====================================================================
-- UPDATE analysis_tooth_area
-- SET lesion_type = 'CALCULUS', area_ratio = 12.5, tooth_score = 62.5, risk_level = 'HIGH'
-- WHERE analysis_result_id = @ar_id AND tooth_number = 31;   -- 대상 치아 번호
--
-- UPDATE analysis_result
-- SET total_calculus_ratio = 12.5,
--     zone_score = 82.5        -- ScoreCalculator: 0.7×평균 + 0.3×최저 toothScore
-- WHERE analysis_result_id = @ar_id;
