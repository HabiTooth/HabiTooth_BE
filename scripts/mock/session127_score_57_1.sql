-- =====================================================================
-- 시연용: 세션 127 의 종합 점수를 57.1 로 맞춘다
--
-- ⚠️ 먼저 알아야 할 것 — 백색광/UV 를 합성하는 산식은 코드에 없다.
--    ScoreCalculator 는 이미지 1장 = analysis_result 1행을 그대로 쓰고,
--    조회 API 는 그 행들을 다음 두 방식 중 하나로 집계한다.
--
--    (a) 단순 평균  : 세션의 최신 SUCCESS 행 6개(구역 3 × 광원 2)의 평균
--                     HistoryService / DashboardService / ReportService
--    (b) 가중 평균  : ScoreCalculator.ZONE_WEIGHTS 로 구역 가중 평균
--                     ScanSessionService.getSessionReport (mesh 화면)
--                     ⚠️ Map<ViewType,Double>.put 이라 같은 구역의 두 광원 중
--                        "나중에 조회된 행"이 앞 행을 덮어쓴다. 어느 쪽이 이길지
--                        JPA 결과 순서에 달려 있어 보장되지 않는다.
--
--    그래서 이 스크립트는 구역별로 백색광 = UV 로 같은 값을 넣는다.
--    (b) 의 덮어쓰기 순서와 무관하게 항상 같은 점수가 나오게 하기 위해서다.
--
--    목표값        LOWER_FRONT 48.0 / LOWER_LEFT_MOLAR 61.3 / OUTER_CENTER 62.0
--    단순 평균 (a) (48.0 + 61.3 + 62.0) × 2 / 6                       = 57.1
--    가중 평균 (b) (0.100×48.0 + 0.065×61.3 + 0.130×62.0) / 0.295     = 57.1
--
-- ⚠️ 조회 API 의 점수 필드는 전부 Integer 다 (HistoryRecordItem.score,
--    DashboardScoreResponse.score, SessionReportResponse.totalScore,
--    MeshCoordinateResponse.averageScore). 화면에는 57.1 이 아니라 "57" 로 뜬다.
--    소수점이 살아있는 점수는 POST /analyze 응답의 sessionScore(Double) 뿐이고,
--    그 값은 AI 결과로부터 즉석 계산되므로 DB 수정으로는 만들 수 없다.
--    프론트가 GET 응답에서 "57.1" 을 받아야 한다면 DTO 를 Double 로 바꿔야 한다.
--
-- 실행: mysql -u <user> -p <db> < scripts/mock/session127_score_57_1.sql
--       Workbench 는 파일 전체 실행(Ctrl+Shift+Enter).
-- =====================================================================

SET @session_id = 127;

-- ---------------------------------------------------------------------
-- 0) 백업 — 되돌릴 때 원본이 필요하다. 이미 있으면 지우지 말고 그대로 둘 것.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS bak_analysis_result_127 AS
SELECT ar.*
FROM analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
WHERE si.session_id = 127;

CREATE TABLE IF NOT EXISTS bak_analysis_tooth_area_127 AS
SELECT ta.*
FROM analysis_tooth_area ta
JOIN analysis_result ar ON ar.analysis_result_id = ta.analysis_result_id
JOIN scan_image si ON si.image_id = ar.scan_image_id
WHERE si.session_id = 127;


START TRANSACTION;

-- ---------------------------------------------------------------------
-- 1) [필수] 구역 점수. 이 한 블록만 실행해도 점수는 57.1 이 된다.
--    구역별로 백색광·UV 에 같은 값을 넣는다 (위 (b) 의 순서 의존성 회피).
--      LOWER_FRONT      86  / 92.8 → 48.0   (ar 314, 315)
--      LOWER_LEFT_MOLAR  0  / 100  → 61.3   (ar 316, 317)
--      OUTER_CENTER    100  / 100  → 62.0   (ar 318, 319)
--    LOWER_LEFT_MOLAR 백색광 0 점(치아 36·37·38 이 전부 치석 100%)은 오검출로
--    보이던 값이라, 이 수정으로 같이 정리된다.
-- ---------------------------------------------------------------------
UPDATE analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
SET ar.zone_score = CASE si.view_type
        WHEN 'LOWER_FRONT'      THEN 48.0
        WHEN 'LOWER_LEFT_MOLAR' THEN 61.3
        WHEN 'OUTER_CENTER'     THEN 62.0
    END,
    ar.zone_valid = TRUE
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS'
  AND si.view_type IN ('LOWER_FRONT', 'LOWER_LEFT_MOLAR', 'OUTER_CENTER');

-- ---------------------------------------------------------------------
-- 2) [선택] 치아 데이터 일관화.
--    zone_score = 0.7 × 평균 tooth_score + 0.3 × 최저 tooth_score 이므로,
--    데이터만 놓고 봤을 때 앞뒤가 맞게 만든다.
--    (재분석하면 어차피 AI 결과로 전부 덮어쓴다 — 시연이 재분석을 안 거치면 생략 가능)
--
--    2-1. 치아별 편차가 있는 LOWER_FRONT 는 비율을 유지한 채 축소한다.
--         tooth_score 를 k 배 하면 zone_score 도 정확히 k 배가 된다.
--         area_ratio 는 tooth_score = 100 - 3.0 × area_ratio 의 역산.
--         ⚠️ MySQL 은 SET 절을 왼쪽부터 평가하므로 area_ratio 를 먼저 써야
--            아직 안 바뀐 tooth_score 를 참조한다. 순서를 바꾸지 말 것.
-- ---------------------------------------------------------------------
SET @k314 = 48.0 / 86.0;    -- ar 314 (LOWER_FRONT / WHITE_LIGHT)
SET @k315 = 48.0 / 92.8;    -- ar 315 (LOWER_FRONT / UV_LIGHT)

UPDATE analysis_tooth_area
SET area_ratio  = ROUND((100 - tooth_score * @k314) / 3.0, 4),
    tooth_score = ROUND(tooth_score * @k314, 4)
WHERE analysis_result_id = 314;

UPDATE analysis_tooth_area
SET area_ratio  = ROUND((100 - tooth_score * @k315) / 3.0, 4),
    tooth_score = ROUND(tooth_score * @k315, 4)
WHERE analysis_result_id = 315;

--    2-2. 나머지 네 구역은 치아 점수가 전부 같은 값(0 또는 100)이라 비례 축소가
--         불가능하다. 목표 구역 점수를 그대로 치아마다 넣는다 (평균 = 최저 = 목표).
UPDATE analysis_tooth_area
SET area_ratio  = ROUND((100 - 61.3) / 3.0, 4),   -- 12.9
    tooth_score = 61.3
WHERE analysis_result_id IN (316, 317);

UPDATE analysis_tooth_area
SET area_ratio  = ROUND((100 - 62.0) / 3.0, 4),   -- 12.6667
    tooth_score = 62.0
WHERE analysis_result_id IN (318, 319);

-- ---------------------------------------------------------------------
-- 3) [선택] risk_level 재계산.
--    ⚠️ 이 값은 대시보드 위험도(GET /dashboard/risk)와 히스토리 maxRiskLevel 을
--       바꾼다. 시연 화면이 특정 위험도 라벨을 기대한다면 이 블록은 건너뛸 것.
--       임계값(20/10/5/2 %)은 FastAPI 쪽 규약을 옮긴 것으로, Spring 코드에는 없다.
-- ---------------------------------------------------------------------
UPDATE analysis_tooth_area ta
JOIN analysis_result ar ON ar.analysis_result_id = ta.analysis_result_id
JOIN scan_image si ON si.image_id = ar.scan_image_id
SET ta.risk_level = CASE
        WHEN ta.area_ratio >= 20 THEN 'CRITICAL'
        WHEN ta.area_ratio >= 10 THEN 'HIGH'
        WHEN ta.area_ratio >= 5  THEN 'MEDIUM'
        WHEN ta.area_ratio >= 2  THEN 'LOW'
        ELSE 'VERY_LOW'
    END
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS';

-- ---------------------------------------------------------------------
-- 4) [선택] 리포트 요약의 병변 비율.
--    ReportService.avgRatio 가 이 컬럼을 구역 평균 내서 내려준다.
--    백색광 = 치석, UV = 치태.
-- ---------------------------------------------------------------------
UPDATE analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
SET ar.total_calculus_ratio = (
        SELECT ROUND(AVG(ta.area_ratio), 2)
        FROM analysis_tooth_area ta
        WHERE ta.analysis_result_id = ar.analysis_result_id
    )
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS'
  AND si.light_type = 'WHITE_LIGHT';

UPDATE analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
SET ar.total_plaque_ratio = (
        SELECT ROUND(AVG(ta.area_ratio), 2)
        FROM analysis_tooth_area ta
        WHERE ta.analysis_result_id = ar.analysis_result_id
    )
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS'
  AND si.light_type = 'UV_LIGHT';

COMMIT;


-- =====================================================================
-- 5) 검증 — 실제 코드의 집계를 그대로 옮긴 쿼리.
--    기대값: 단순 평균 57.1 (화면 57) / 가중 평균 57.1 (화면 57)
--            stored_zone_score = recomputed_zone_score
-- =====================================================================
WITH latest AS (
    SELECT ar.analysis_result_id, ar.zone_score, si.view_type, si.light_type
    FROM analysis_result ar
    JOIN scan_image si ON si.image_id = ar.scan_image_id
    WHERE si.session_id = @session_id
      AND ar.analysis_status = 'SUCCESS'
      AND ar.analysis_result_id = (
          SELECT MAX(a2.analysis_result_id)
          FROM analysis_result a2
          WHERE a2.scan_image_id = ar.scan_image_id
            AND a2.analysis_status = 'SUCCESS'
      )
),
per_zone AS (
    -- 백색광 = UV 로 맞췄으므로 AVG 든 MIN 이든 같은 값이 나온다.
    -- (두 값이 다르면 실제 코드는 "나중 행"을 쓰므로 여기 결과와 어긋날 수 있다)
    SELECT view_type,
           AVG(zone_score) AS zone_score,
           CASE view_type
               WHEN 'UPPER_RIGHT_MOLAR'    THEN 0.055
               WHEN 'UPPER_RIGHT_PREMOLAR' THEN 0.055
               WHEN 'UPPER_FRONT'          THEN 0.070
               WHEN 'UPPER_LEFT_PREMOLAR'  THEN 0.055
               WHEN 'UPPER_LEFT_MOLAR'     THEN 0.055
               WHEN 'LOWER_RIGHT_MOLAR'    THEN 0.065
               WHEN 'LOWER_RIGHT_PREMOLAR' THEN 0.065
               WHEN 'LOWER_FRONT'          THEN 0.100
               WHEN 'LOWER_LEFT_PREMOLAR'  THEN 0.065
               WHEN 'LOWER_LEFT_MOLAR'     THEN 0.065
               WHEN 'OUTER_RIGHT'          THEN 0.11
               WHEN 'OUTER_CENTER'         THEN 0.13
               WHEN 'OUTER_LEFT'           THEN 0.11
               ELSE 0
           END AS weight
    FROM latest
    GROUP BY view_type
)
SELECT '단순 평균 (히스토리·대시보드·리포트)' AS metric,
       ROUND(AVG(zone_score), 1) AS score,
       ROUND(AVG(zone_score))    AS shown_on_screen
FROM latest
UNION ALL
SELECT '가중 평균 (세션 리포트 / mesh)',
       ROUND(SUM(zone_score * weight) / NULLIF(SUM(weight), 0), 1),
       ROUND(SUM(zone_score * weight) / NULLIF(SUM(weight), 0))
FROM per_zone;

-- 저장값 ↔ 치아 점수 교차 검증 (두 값이 같아야 데이터가 앞뒤로 맞는 상태다)
SELECT ar.analysis_result_id, si.view_type, si.light_type,
       ar.zone_score AS stored_zone_score,
       COUNT(ta.analysis_tooth_area_id) AS teeth,
       ROUND(0.7 * AVG(ta.tooth_score) + 0.3 * MIN(ta.tooth_score), 1) AS recomputed_zone_score,
       ar.total_calculus_ratio, ar.total_plaque_ratio
FROM analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
LEFT JOIN analysis_tooth_area ta ON ta.analysis_result_id = ar.analysis_result_id
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS'
GROUP BY ar.analysis_result_id, si.view_type, si.light_type,
         ar.zone_score, ar.total_calculus_ratio, ar.total_plaque_ratio
ORDER BY si.view_type, si.light_type;


-- =====================================================================
-- 6) 되돌리기 — 0) 의 백업 테이블에서 원상 복구한다. 필요할 때 주석을 풀 것.
-- =====================================================================
-- START TRANSACTION;
--
-- UPDATE analysis_result ar
-- JOIN bak_analysis_result_127 b ON b.analysis_result_id = ar.analysis_result_id
-- SET ar.zone_score           = b.zone_score,
--     ar.zone_valid           = b.zone_valid,
--     ar.total_calculus_ratio = b.total_calculus_ratio,
--     ar.total_plaque_ratio   = b.total_plaque_ratio;
--
-- UPDATE analysis_tooth_area ta
-- JOIN bak_analysis_tooth_area_127 b ON b.analysis_tooth_area_id = ta.analysis_tooth_area_id
-- SET ta.area_ratio  = b.area_ratio,
--     ta.tooth_score = b.tooth_score,
--     ta.risk_level  = b.risk_level;
--
-- COMMIT;
