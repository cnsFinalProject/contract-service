-- 바로바로 contract_db V5 (2026-12-18) · 코드 값을 API 명세 이름에 맞춤
-- 연결 방식 REMOTE → INVITE (API ContractDetail.method), 서명 방식도 같은 이름으로 IN_PERSON_QR → QR · REMOTE → INVITE.
-- 변경 묶음 끝난 이유에 SIGN_EXPIRED · SCHEDULE_CHANGED (API change_batch.endReason), 변경 요청에 끝난 이유 칸 (API ChangeRequest.endReason).
-- CHECK는 고칠 수 없어 지우고 값을 바꾼 뒤 다시 건다. 이미 만료(EXPIRED)된 변경 요청은 이유를 알 수 없어 ANSWER_EXPIRED로 채운다.
ALTER TABLE tb_ctpt_lnkg_t DROP CONSTRAINT ck_ctpt_lnkg_mth_cd;
UPDATE tb_ctpt_lnkg_t SET mth_cd = 'INVITE' WHERE mth_cd = 'REMOTE';
ALTER TABLE tb_ctpt_lnkg_t ADD CONSTRAINT ck_ctpt_lnkg_mth_cd CHECK (mth_cd IN ('QR', 'INVITE'));

ALTER TABLE tb_sign_d DROP CONSTRAINT ck_sign_mth_cd;
UPDATE tb_sign_d SET mth_cd = CASE mth_cd WHEN 'IN_PERSON_QR' THEN 'QR' WHEN 'REMOTE' THEN 'INVITE' END WHERE mth_cd IN ('IN_PERSON_QR', 'REMOTE');
ALTER TABLE tb_sign_d ADD CONSTRAINT ck_sign_mth_cd CHECK ((mth_cd = 'QR' AND ftf_rcd_sn IS NOT NULL AND rmte_sign_dmnd_sn IS NULL) OR (mth_cd = 'INVITE' AND rmte_sign_dmnd_sn IS NOT NULL AND ftf_rcd_sn IS NULL) OR (mth_cd = 'APP' AND ftf_rcd_sn IS NULL AND rmte_sign_dmnd_sn IS NULL));

ALTER TABLE tb_chg_bndl_t DROP CONSTRAINT ck_chg_bndl_end_rsn_cd;
ALTER TABLE tb_chg_bndl_t ADD CONSTRAINT ck_chg_bndl_end_rsn_cd CHECK (end_rsn_cd IS NULL OR end_rsn_cd IN ('WITHDRAWN', 'REJECTED', 'EXPIRED', 'SIGN_EXPIRED', 'SCHEDULE_CHANGED'));

ALTER TABLE tb_chg_dmnd_t ADD COLUMN end_rsn_cd VARCHAR(20) NULL COMMENT '종료사유코드' AFTER expry_dt;
UPDATE tb_chg_dmnd_t SET end_rsn_cd = 'ANSWER_EXPIRED' WHERE stts_cd = 'EXPIRED';
ALTER TABLE tb_chg_dmnd_t
  ADD CONSTRAINT ck_chg_dmnd_end_rsn CHECK ((stts_cd = 'EXPIRED') = (end_rsn_cd IS NOT NULL)),
  ADD CONSTRAINT ck_chg_dmnd_end_rsn_cd CHECK (end_rsn_cd IS NULL OR end_rsn_cd IN ('ANSWER_EXPIRED', 'SIGN_EXPIRED', 'SCHEDULE_CHANGED'));
