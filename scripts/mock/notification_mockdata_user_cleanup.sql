-- =====================================================================
-- 알림함 mock 데이터 정리
-- scripts/mock/notification_mockdata_user.sql 로 넣은 알림을 제거한다.
-- 실행: mysql -u <user> -p habitooth < scripts/mock/notification_mockdata_user_cleanup.sql
-- =====================================================================

DELETE FROM notification
WHERE user_id = (SELECT user_id FROM users WHERE email = 'mockdata@habitooth.dev');
