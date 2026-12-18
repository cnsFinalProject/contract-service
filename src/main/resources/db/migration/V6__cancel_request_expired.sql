-- 바로바로 contract_db V6 (2026-12-18) · 송금 전 취소 요청 상태를 API 명세에 맞춤 (cancel_request.status)
-- VOIDED(송금이 먼저 시작돼 요청이 무효)를 빼고 EXPIRED(송금 기한이 지나 계약이 자동 취소 UNSENT_24H될 때 열린 요청을 함께 닫음)를 넣는다.
-- 열린 요청이 있으면 송금을 막으므로(API-CTR-23 CANCEL_PENDING) VOIDED가 생길 일이 없다 (12-18 contract 담당 답).
-- 옛 VOIDED 행은 효력 없이 닫힌 요청이라 EXPIRED로 옮긴다. 24시간 단독 취소(DEADLINE_PASSED)는 ACCEPTED만 남으므로 그 종류의 VOIDED 행이 있으면 마지막 문장에서 멈춘다.
-- 순서: 상태 규칙을 잠시 넓힘(VOIDED · EXPIRED 둘 다) → 값을 옮김 → 두 규칙을 문장 하나로 바꿈.
-- MariaDB ALTER는 되돌릴 수 없어서 규칙을 지우기만 하는 문장을 두지 않는다. 마지막 문장이 실패해도 넓힌 상태 규칙과 옛 단독 취소 규칙이 그대로 남는다.
-- 멈췄으면 남은 VOIDED 행을 보고 고친 뒤 다시 돌린다. 처음부터 다시 돌려도 된다.
ALTER TABLE tb_rtrcn_dmnd_t
  DROP CONSTRAINT ck_rtrcn_dmnd_stts_cd,
  ADD CONSTRAINT ck_rtrcn_dmnd_stts_cd CHECK (stts_cd IN ('REQUESTED', 'ACCEPTED', 'REJECTED', 'WITHDRAWN', 'VOIDED', 'EXPIRED'));
UPDATE tb_rtrcn_dmnd_t SET stts_cd = 'EXPIRED' WHERE stts_cd = 'VOIDED' AND dmnd_type_cd = 'MUTUAL';
ALTER TABLE tb_rtrcn_dmnd_t
  DROP CONSTRAINT ck_rtrcn_dmnd_term,
  DROP CONSTRAINT ck_rtrcn_dmnd_stts_cd,
  ADD CONSTRAINT ck_rtrcn_dmnd_term CHECK (dmnd_type_cd <> 'DEADLINE_PASSED' OR (stts_cd = 'ACCEPTED' AND rspdnt_sn IS NULL)),
  ADD CONSTRAINT ck_rtrcn_dmnd_stts_cd CHECK (stts_cd IN ('REQUESTED', 'ACCEPTED', 'REJECTED', 'WITHDRAWN', 'EXPIRED'));
