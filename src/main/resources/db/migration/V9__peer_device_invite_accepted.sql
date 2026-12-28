-- 바로바로 contract_db V9 (2026-12-28) · 상대 확인에 기기 값과 IP를 더하고, 초대 상태에 ACCEPTED(수락함)를 더한다
-- 1) tb_ctpt_idnty_l: 응답한 기기의 식별값(istr_id)과 IP(ip_addr). IP는 초대로 연결할 때만 넣고 대면(QR)은 비운다.
--    istr_id는 기본값 없이 꼭 받는다. 이 표에 저장하는 기능은 아직 열리지 않아 옮길 행이 없다.
-- 2) tb_rmte_sign_dmnd_t: 열어 본 초대가 끝나도 연 시각(opn_dt)을 남길 수 있게 시각 규칙을 바꾼다.
--    SENT                          opn_dt 없음 · end_dt 없음
--    OPENED                        opn_dt 있음 · end_dt 없음
--    ACCEPTED                      opn_dt 있음 · end_dt 있음
--    DECLINED · WITHDRAWN · EXPIRED  opn_dt 있어도 되고 없어도 됨 · end_dt 있음
--    옛 규칙에 맞던 행은 새 규칙에도 모두 맞는다. 규칙을 지우기만 하는 문장이 없도록 ALTER 하나로 바꾼다.
ALTER TABLE tb_ctpt_idnty_l
  ADD COLUMN istr_id VARCHAR(64) NOT NULL COMMENT '기기아이디' AFTER rspns_dt,
  ADD COLUMN ip_addr VARCHAR(45) NULL COMMENT 'IP주소' AFTER istr_id;

ALTER TABLE tb_rmte_sign_dmnd_t
  DROP CONSTRAINT ck_rmte_sign_dmnd_stts_cd,
  DROP CONSTRAINT ck_rmte_sign_dmnd_opn,
  DROP CONSTRAINT ck_rmte_sign_dmnd_end,
  ADD CONSTRAINT ck_rmte_sign_dmnd_stts_cd CHECK (stts_cd IN ('SENT', 'OPENED', 'ACCEPTED', 'EXPIRED', 'WITHDRAWN', 'DECLINED')),
  ADD CONSTRAINT ck_rmte_sign_dmnd_opn CHECK ((stts_cd <> 'SENT' OR opn_dt IS NULL) AND (stts_cd NOT IN ('OPENED', 'ACCEPTED') OR opn_dt IS NOT NULL)),
  ADD CONSTRAINT ck_rmte_sign_dmnd_end CHECK ((stts_cd IN ('ACCEPTED', 'EXPIRED', 'WITHDRAWN', 'DECLINED')) = (end_dt IS NOT NULL));
