-- =============================================================================
-- LLM 리포트 목업 데이터 정리 (user_id = 4)
-- scripts/mock/llm_report_user4.sql 로 넣은 데이터를 제거한다.
--
-- 실행:  mysql -u <user> -p habitooth < scripts/mock/llm_report_user4_cleanup.sql
--
-- scan_session 을 지우면 scan_image / analysis_result / analysis_tooth_area /
-- llm_report 는 FK CASCADE 로 함께 삭제된다.
-- 목업으로 새로 만든 user 4 / MOCK-DEVICE-0001 은 다른 데이터와 얽힐 수 있어 남겨 둔다.
-- =============================================================================

DELETE ss FROM scan_session ss
JOIN scan_image si ON si.session_id = ss.session_id
WHERE ss.user_id = 4
  AND si.s3_url LIKE 'mock://llm-seed/%';
