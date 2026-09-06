-- =====================================================================
-- 알림함(notification) mock 데이터 — FE 알림함 화면 테스트용
-- 대상 계정: mockdata@habitooth.dev / Mock1234!
--   (scripts/mock-data/mock_data.sql 로 먼저 생성돼 있어야 한다)
-- 문구/링크/dedupe_key 포맷은 NotificationRules.java 실제 생성 로직과 동일하게 맞췄다.
-- 재실행 안전: 이 계정의 기존 알림을 모두 지우고 다시 넣는다.
-- 실행: mysql -u <user> -p habitooth < scripts/mock/notification_mockdata_user.sql
-- 정리: scripts/mock/notification_mockdata_user_cleanup.sql
-- =====================================================================
START TRANSACTION;

SET @uid = (SELECT user_id FROM users WHERE email = 'mockdata@habitooth.dev');
-- @uid 가 NULL 이면(계정이 없으면) 아래 INSERT 가 user_id NOT NULL 제약에 걸려
-- 바로 에러가 나므로, mock_data.sql 을 먼저 돌리지 않은 상태를 조용히 넘어가지 않는다.

DELETE FROM notification WHERE user_id = @uid;

INSERT INTO notification
    (user_id, type, title, body, link, is_read, dedupe_key, created_at, updated_at)
VALUES
    -- 오래된 순으로 삽입 (목록은 notification_id DESC 로 조회되므로, 나중에 넣은 게 위로 온다)
    (@uid, 'CHECKUP', '정기 검진 받을 때가 됐어요', '마지막 치과 방문이 6개월 전이에요.',
     '/clinics', 1, 'CHECKUP:2026-09', NOW() - INTERVAL 6 DAY, NOW() - INTERVAL 6 DAY),

    (@uid, 'STREAK', '7일 연속 스캔했어요', '꾸준히 기록하면 변화가 더 잘 보여요.',
     '/streak', 1, 'STREAK:7', NOW() - INTERVAL 4 DAY, NOW() - INTERVAL 4 DAY),

    (@uid, 'SCAN_REMINDER', '3일째 스캔 기록이 없어요', '오늘 한 번 찍어두면 변화를 이어서 볼 수 있어요.',
     '/scan', 1, 'SCAN_REMINDER:2026-09-03', NOW() - INTERVAL 3 DAY, NOW() - INTERVAL 3 DAY),

    (@uid, 'REPORT_READY', '분석 리포트가 준비됐어요', '이번 스캔 점수는 65점이에요.',
     '/report/990001', 1, 'REPORT_READY:990001', NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 1 DAY),

    (@uid, 'RISK_ALERT', '치석 위험도가 ''위험''이에요', '리포트에서 어느 부위인지 확인해 보세요.',
     '/report/990001', 0, 'RISK_ALERT:990001', NOW() - INTERVAL 20 HOUR, NOW() - INTERVAL 20 HOUR),

    (@uid, 'STREAK', '30일 연속 스캔했어요', '꾸준히 기록하면 변화가 더 잘 보여요.',
     '/streak', 0, 'STREAK:30', NOW() - INTERVAL 5 HOUR, NOW() - INTERVAL 5 HOUR),

    (@uid, 'REPORT_READY', '분석 리포트가 준비됐어요', '이번 스캔 점수는 88점이에요.',
     '/report/990002', 0, 'REPORT_READY:990002', NOW() - INTERVAL 10 MINUTE, NOW() - INTERVAL 10 MINUTE);

COMMIT;

-- ---------------------------------------------------------------------------
-- 결과 확인
-- ---------------------------------------------------------------------------
SELECT notification_id, type, title, is_read, created_at
FROM notification
WHERE user_id = @uid
ORDER BY notification_id DESC;
