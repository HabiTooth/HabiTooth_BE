-- 전시회 시연용 계정 플래그. true 인 계정의 촬영은 FastAPI task/init · capture/quality-check 에 demo_mode=true 로
-- 전달되어 구강 모형(모델) 데이터용 분석 파이프라인을 탄다. 일반 회원가입은 항상 false 이며,
-- 시연 계정은 가입 후 운영자가 DB 에서 직접 true 로 바꾼다(API 로 변경 불가).
ALTER TABLE users
    ADD COLUMN demo_mode BOOLEAN NOT NULL DEFAULT FALSE AFTER report_notification_enabled;
