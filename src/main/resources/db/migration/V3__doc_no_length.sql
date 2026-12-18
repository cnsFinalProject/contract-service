-- 바로바로 contract_db V3 (2026-12-18) · 문서번호 칸 길이를 표준 도메인에 맞춤
-- 차용증 버전 번호(tb_ctrt_ver_d.ver_doc_no)와 문서 서비스의 문서번호가 VARCHAR(40)이라 문서번호 칸을 모두 40자로 맞춘다.
-- 늘리기만 하므로 기존 값은 그대로 남는다. NULL 여부와 설명은 V2와 같다.
ALTER TABLE tb_ctrt_m MODIFY COLUMN doc_no VARCHAR(40) NULL COMMENT '문서번호';
