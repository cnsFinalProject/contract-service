-- Flyway V8 (2026-12-22): 공통 열 네 칸(최초등록자 · 생성일시 · 최종수정자 · 수정일시)을 모든 표에 맞춘다
--   강사님 DB 확인 의견: 행을 누가 만들고 바꿨는지, 사람이 아니라 서비스가 했으면 어느 서비스인지 남긴다.
--   값: MBR:<회원 ID(sn)> · OPTR:<운영자 ID(sn)> · SVC:<서비스 이름>. 요청한 회원 · 운영자를 적고, 예약 작업 · 이벤트 처리처럼
--   사람이 시키지 않은 일만 SVC. 앱이 비우면 기본값 SVC:contract-service이라, 이미 있는 행도 이 값으로 채워진다(자동으로 누구인지 알 수는 없다).
--   칸 순서는 등록자 → 생성일시 → 수정자 → 수정일시. 기록만 쌓던 표에도 수정자 · 수정일시를 둔다(값은 보통 등록 때와 같다).
--   shedlock은 라이브러리 표라 뺀다. 앞글자 · 대소문자는 ck_<표>_rgtr가 막는다.
ALTER TABLE tb_ctpt_lnkg_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER cfmtn_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_ctpt_lnkg_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_ctpt_idnty_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER rspns_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_ctpt_idnty_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_ctpt_idnty_l SET mdfcn_dt = crt_dt;

ALTER TABLE tb_rmte_sign_dmnd_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER end_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_rmte_sign_dmnd_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_qrcd_issu_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER expry_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_qrcd_issu_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_ftf_rcd_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER rcd_hash,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_ftf_rcd_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_ftf_rcd_l SET mdfcn_dt = crt_dt;

ALTER TABLE tb_ctrt_m
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER ver,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_ctrt_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_ctrt_prp_d
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER acpt_flag,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_ctrt_prp_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_prp_inst_d
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER prn_amt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_prp_inst_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_prp_inst_d SET mdfcn_dt = crt_dt;

ALTER TABLE tb_ctrt_ver_d
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER doc_hash,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_ctrt_ver_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_ctrt_ver_d SET mdfcn_dt = crt_dt;

ALTER TABLE tb_sign_d
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER istr_info_cn,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_sign_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_sign_d SET mdfcn_dt = crt_dt;

ALTER TABLE tb_sfty_idnty_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER rslt_cd,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_sfty_idnty_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_sfty_idnty_l SET mdfcn_dt = crt_dt;

ALTER TABLE tb_chg_bndl_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER end_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_chg_bndl_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_chg_dmnd_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER opn_key,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER prcs_dt,
  ADD CONSTRAINT ck_chg_dmnd_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_rtrcn_dmnd_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER opn_key,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_rtrcn_dmnd_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_ctrt_stts_hstry_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER bss_evt_id,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_ctrt_stts_hstry_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_ctrt_stts_hstry_l SET mdfcn_dt = crt_dt;

ALTER TABLE tb_otbx_evt_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER stts_cd,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER pstg_dt,
  ADD CONSTRAINT ck_otbx_evt_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_prcs_evt_l
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최초등록자아이디' AFTER prcs_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:contract-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD COLUMN mdfcn_dt DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '수정일시' AFTER last_mdfr_id,
  ADD CONSTRAINT ck_prcs_evt_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

UPDATE tb_prcs_evt_l SET mdfcn_dt = crt_dt;
