-- =====================================================================
-- 세션 종합 점수를 DB 에서 그대로 재현한다 (SELECT 전용, 아무것도 바꾸지 않는다)
--
-- 배포 서버 DB 처럼 앱을 띄워볼 수 없는 환경에서, 데이터를 고치기 전/후에
-- "그래서 화면에 몇 점이 뜨는가"를 미리 확인하는 용도다.
--
-- ⚠️ 백색광(치석)과 UV(치태)를 하나의 구역 점수로 합성하는 산식은 코드에 없다.
--    (예전 버전의 이 스크립트에 있던 "100 - 치석감점 - 0.6×치태감점"은 실제 코드
--     어디에도 없는 가정이었다. 그 모델로 계산하면 실제 화면 값과 어긋난다.)
--    이미지 1장 = analysis_result 1행이고, 조회 API 는 그 행들을 그대로 집계한다.
--
--   1) 이미지별 zone_score : analysis_result 에 저장된 값
--                            (= 0.7 × 평균 tooth_score + 0.3 × 최저 tooth_score)
--   2) 단순 평균           : 최신 SUCCESS 행 전체의 평균 → Integer 로 반올림
--                            HistoryService.calcAvgScore / DashboardService.calcAvgScore
--                            / ReportService.getSessionReport
--   3) 구역 가중 평균      : ScoreCalculator.sessionScore (ZONE_WEIGHTS)
--                            ScanSessionService.getSessionReport (mesh 화면)
--                            ⚠️ 실제 코드는 Map<ViewType,Double> 이라 한 구역에
--                               백색광·UV 두 행이 있으면 "나중 행"이 앞 행을 덮어쓴다.
--                               아래 쿼리는 참고로 두 광원의 평균을 쓰므로, 두 값이
--                               다르면 실제 화면과 어긋날 수 있다. 두 광원을 같은
--                               값으로 맞춰두면 이 차이가 사라진다.
--
-- ⚠️ WITH ... AS (...) 부터 마지막 SELECT 까지가 "한 문장"이다. CTE 블록만 잘라서
--    실행하면 1064 문법 오류가 난다. Workbench 는 문장 안에 커서를 두고 Ctrl+Enter,
--    파일 전체는 Ctrl+Shift+Enter 로 실행할 것.
--
-- 실행: mysql -u <user> -p <db> < scripts/mock/session_score_check.sql
-- =====================================================================

SET @session_id = 127;

WITH latest AS (
    -- 이미지별 최신 SUCCESS 분석 결과 1건 (재분석으로 쌓인 과거 행 제외)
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
    SELECT view_type,
           MIN(CASE WHEN light_type = 'WHITE_LIGHT' THEN zone_score END) AS white_score,
           MIN(CASE WHEN light_type = 'UV_LIGHT'    THEN zone_score END) AS uv_score,
           AVG(zone_score)                                               AS zone_score,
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
-- 구역별 내역 (white_score ≠ uv_score 면 가중 평균 결과를 신뢰하지 말 것)
SELECT view_type AS metric, white_score, uv_score,
       ROUND(zone_score, 1) AS score, weight, NULL AS shown_on_screen
FROM per_zone
UNION ALL
-- 화면에 뜨는 값 두 가지 (API 마다 집계 방식이 다르다)
SELECT '=> 단순 평균 (히스토리·대시보드·리포트)', NULL, NULL,
       ROUND(AVG(zone_score), 1), NULL, ROUND(AVG(zone_score))
FROM latest
UNION ALL
SELECT '=> 구역 가중 평균 (세션 리포트 / mesh)', NULL, NULL,
       ROUND(SUM(zone_score * weight) / NULLIF(SUM(weight), 0), 1), NULL,
       ROUND(SUM(zone_score * weight) / NULLIF(SUM(weight), 0))
FROM per_zone;


-- =====================================================================
-- [참고] zone_score 가 tooth_score 들과 맞는지 교차 검증
--   저장된 zone_score 를 손으로 고쳤을 때, 재분석하면 이 계산식으로 덮어써진다.
--   두 값이 다르면 "지금 화면 값"과 "재분석 후 값"이 달라진다는 뜻이다.
-- =====================================================================
SELECT ar.analysis_result_id, si.view_type, si.light_type,
       ar.zone_score                                   AS stored_zone_score,
       COUNT(ta.analysis_tooth_area_id)                AS teeth,
       ROUND(0.7 * AVG(ta.tooth_score) + 0.3 * MIN(ta.tooth_score), 1) AS recomputed_zone_score
FROM analysis_result ar
JOIN scan_image si ON si.image_id = ar.scan_image_id
LEFT JOIN analysis_tooth_area ta ON ta.analysis_result_id = ar.analysis_result_id
WHERE si.session_id = @session_id
  AND ar.analysis_status = 'SUCCESS'
GROUP BY ar.analysis_result_id, si.view_type, si.light_type, ar.zone_score
ORDER BY si.view_type, si.light_type;
