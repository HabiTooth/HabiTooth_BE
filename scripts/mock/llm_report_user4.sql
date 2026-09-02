-- =============================================================================
-- LLM 리포트 목업 데이터 (user_id = 4)
-- =============================================================================
-- 목적
--   1) GET  /api/reports/scan-sessions/{id}/llm-report  → 바로 응답이 나오도록
--      "현재 세션"에 llm_report 1행을 미리 넣어 둔다.
--   2) POST /api/reports/scan-sessions/{id}/llm-report  → 재생성도 돌릴 수 있도록
--      analysis_result / analysis_tooth_area 를 채운다. (EEVE 서버 :8001 필요)
--   3) 이전 완료 세션도 하나 만들어 prevIssues(신규/유지/해소) 로직까지 확인 가능.
--
-- 실행:  mysql -u <user> -p habitooth < scripts/mock/llm_report_user4.sql
-- 정리:  scripts/mock/llm_report_user4_cleanup.sql
--
-- 재실행 안전: 맨 앞에서 이전 목업(s3_url LIKE 'mock://llm-seed/%')을 지우고 다시 넣는다.
-- 주의: user 4 가 없으면 새로 만든다(로그인 비번 test1234). 이미 있으면 그대로 사용.
-- =============================================================================

START TRANSACTION;

-- ---------------------------------------------------------------------------
-- 0. 이전 목업 정리 (scan_session 삭제 → scan_image/analysis_*/llm_report 는 FK CASCADE)
-- ---------------------------------------------------------------------------
DELETE ss FROM scan_session ss
JOIN scan_image si ON si.session_id = ss.session_id
WHERE ss.user_id = 4
  AND si.s3_url LIKE 'mock://llm-seed/%';

-- ---------------------------------------------------------------------------
-- 1. user 4 / device 보장
-- ---------------------------------------------------------------------------
INSERT INTO users (user_id, email, password_hash, name, birth_date, created_at, updated_at)
SELECT 4,
       'mock.user4@habitooth.test',
       '$2a$10$Bb9IaHvv4MqKcERC/Ahtmu6Q05M7VnUJfDF9HuHRh7pr.UbAFmNLW',  -- test1234
       '목업유저4',
       '1996-04-04',
       NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM users WHERE user_id = 4);

INSERT INTO device (serial_number, model_name, firmware_version, created_at, updated_at)
SELECT 'MOCK-DEVICE-0001', 'HabiTooth-Scanner-V1', '1.0.0', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM device WHERE serial_number = 'MOCK-DEVICE-0001');

SET @did = (SELECT device_id FROM device WHERE serial_number = 'MOCK-DEVICE-0001');

-- ===========================================================================
-- 2. 이전 세션 (30일 전, COMPLETED) — 이슈: 16 치석 / 24 치태 / 36 치태
-- ===========================================================================
INSERT INTO scan_session (user_id, device_id, status, started_at, completed_at, created_at, updated_at)
VALUES (4, @did, 'COMPLETED',
        NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY,
        NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY);
SET @prev_session = LAST_INSERT_ID();

INSERT INTO scan_image (session_id, light_type, view_type, s3_url, captured_at, created_at)
VALUES (@prev_session, 'WHITE_LIGHT', 'UPPER_RIGHT',
        'mock://llm-seed/prev-upper-right.jpg',
        NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY);
SET @prev_img = LAST_INSERT_ID();

INSERT INTO analysis_result
    (scan_image_id, analysis_status, view_type, ai_task_id,
     total_score, zone_score, zone_valid, detected_tooth_count, score_version,
     total_calculus_ratio, total_plaque_ratio, recommendation, created_at, updated_at)
VALUES
    (@prev_img, 'SUCCESS', 'UPPER_RIGHT', 'mock-task-prev',
     72, 72, b'1', 6, 'v2.1',
     3.1, 4.2, '정기적인 스케일링을 권장합니다.',
     NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY);
SET @prev_ar = LAST_INSERT_ID();

INSERT INTO analysis_tooth_area
    (analysis_result_id, area_id, tooth_number, template_region_id,
     lesion_type, area_ratio, tooth_score, risk_level, polygon_json, created_at, updated_at)
VALUES
    (@prev_ar, 1, 16, 'UR-16', 'CALCULUS', 12.0, 76.0, 'HIGH',   '[]', NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY),
    (@prev_ar, 2, 24, 'UL-24', 'PLAQUE',    8.0, 84.0, 'MEDIUM', '[]', NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY),
    (@prev_ar, 3, 36, 'LL-36', 'PLAQUE',    5.0, 90.0, 'LOW',    '[]', NOW() - INTERVAL 30 DAY, NOW() - INTERVAL 30 DAY);

-- ===========================================================================
-- 3. 현재 세션 (2일 전, COMPLETED) — 이슈: 16 치석(유지) / 24 치태(유지) / 46 치석(신규)
--    → 이전 대비 36 치태는 "해소"
-- ===========================================================================
INSERT INTO scan_session (user_id, device_id, status, started_at, completed_at, created_at, updated_at)
VALUES (4, @did, 'COMPLETED',
        NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY,
        NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);
SET @cur_session = LAST_INSERT_ID();

INSERT INTO scan_image (session_id, light_type, view_type, s3_url, captured_at, created_at)
VALUES (@cur_session, 'WHITE_LIGHT', 'UPPER_RIGHT',
        'mock://llm-seed/cur-upper-right.jpg',
        NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);
SET @cur_img_ur = LAST_INSERT_ID();

INSERT INTO scan_image (session_id, light_type, view_type, s3_url, captured_at, created_at)
VALUES (@cur_session, 'WHITE_LIGHT', 'LOWER_RIGHT',
        'mock://llm-seed/cur-lower-right.jpg',
        NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);
SET @cur_img_lr = LAST_INSERT_ID();

-- 3-1. 위 오른쪽 구역 결과
INSERT INTO analysis_result
    (scan_image_id, analysis_status, view_type, ai_task_id,
     total_score, zone_score, zone_valid, detected_tooth_count, score_version,
     total_calculus_ratio, total_plaque_ratio, recommendation, created_at, updated_at)
VALUES
    (@cur_img_ur, 'SUCCESS', 'UPPER_RIGHT', 'mock-task-cur-ur',
     70, 70, b'1', 6, 'v2.1',
     3.4, 3.0, '치석이 지속적으로 관찰됩니다. 스케일링을 권장합니다.',
     NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);
SET @cur_ar_ur = LAST_INSERT_ID();

INSERT INTO analysis_tooth_area
    (analysis_result_id, area_id, tooth_number, template_region_id,
     lesion_type, area_ratio, tooth_score, risk_level, polygon_json, created_at, updated_at)
VALUES
    (@cur_ar_ur, 1, 16, 'UR-16', 'CALCULUS', 13.0, 74.0, 'HIGH',   '[]', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY),
    (@cur_ar_ur, 2, 24, 'UL-24', 'PLAQUE',    7.0, 86.0, 'MEDIUM', '[]', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY),
    (@cur_ar_ur, 3, 14, 'UR-14', NULL,        0.0, 100.0, 'VERY_LOW', '[]', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);

-- 3-2. 아래 오른쪽 구역 결과 (신규 이슈 46)
INSERT INTO analysis_result
    (scan_image_id, analysis_status, view_type, ai_task_id,
     total_score, zone_score, zone_valid, detected_tooth_count, score_version,
     total_calculus_ratio, total_plaque_ratio, recommendation, created_at, updated_at)
VALUES
    (@cur_img_lr, 'SUCCESS', 'LOWER_RIGHT', 'mock-task-cur-lr',
     82, 82, b'1', 5, 'v2.1',
     1.8, 1.2, '전반적으로 양호하나 46번 치아에 초기 치석이 있습니다.',
     NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);
SET @cur_ar_lr = LAST_INSERT_ID();

INSERT INTO analysis_tooth_area
    (analysis_result_id, area_id, tooth_number, template_region_id,
     lesion_type, area_ratio, tooth_score, risk_level, polygon_json, created_at, updated_at)
VALUES
    (@cur_ar_lr, 1, 46, 'LR-46', 'CALCULUS', 6.0, 88.0, 'MEDIUM', '[]', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY),
    (@cur_ar_lr, 2, 44, 'LR-44', NULL,       0.0, 100.0, 'VERY_LOW', '[]', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY);

-- ===========================================================================
-- 4. 현재 세션 llm_report (GET 이 바로 응답하도록 사전 저장)
--    riskDetailJson  = List<LlmReportResult.RiskDetailItem>
--    managementJson  = List<LlmReportResult.ManagementItem>
-- ===========================================================================
INSERT INTO llm_report (scan_session_id, risk_detail_json, management_json, disclaimer, created_at, updated_at)
VALUES (
    @cur_session,
    '[{"title":"오른쪽 위 어금니 치석","detail":"오른쪽 위 어금니(16번)에 치석이 형성되어 잇몸 염증 위험이 높습니다. 이전 검사에서도 발견된 부위로 계속 관리가 필요합니다.","riskLevel":"HIGH"},{"title":"왼쪽 위 어금니 치태","detail":"왼쪽 위 24번 치아에 치태가 남아 있습니다. 이전 검사에 이어 반복적으로 관찰되는 부위입니다.","riskLevel":"MEDIUM"},{"title":"오른쪽 아래 어금니 치석","detail":"오른쪽 아래 46번 치아에서 새롭게 치석이 확인되었습니다. 초기 단계이므로 지금 관리하면 쉽게 개선할 수 있습니다.","riskLevel":"MEDIUM"}]',
    '[{"title":"치과 스케일링 예약","detail":"6개월 이상 스케일링을 받지 않았다면 가까운 치과에서 전문가 스케일링을 받으세요. 16번, 46번 부위를 함께 이야기하면 좋습니다."},{"title":"치실 사용 습관화","detail":"어금니 사이 치태가 반복적으로 관찰됩니다. 하루 한 번, 잠자기 전 치실로 치아 사이를 청소하세요."},{"title":"바스 칫솔질법 적용","detail":"칫솔을 잇몸 경계에 45도로 대고 부드럽게 진동하듯 닦으면 치석이 잘 생기는 잇몸선을 효과적으로 관리할 수 있습니다."}]',
    '이 리포트는 AI 분석 결과를 바탕으로 자동 생성된 참고 자료이며, 실제 진단이나 치료를 대체하지 않습니다. 정확한 상태는 치과 전문의의 진료를 통해 확인하세요.',
    NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY
);

COMMIT;

-- ---------------------------------------------------------------------------
-- 결과 확인 — 아래 session_id 를 API 경로에 사용
-- ---------------------------------------------------------------------------
SELECT '이전 세션'  AS label, @prev_session AS session_id
UNION ALL
SELECT '현재 세션(테스트 대상)', @cur_session;
