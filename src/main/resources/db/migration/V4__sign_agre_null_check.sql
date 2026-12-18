-- 바로바로 contract_db V4 (2026-12-18) · 최초 서명의 필수 확인 두 칸이 비어 있으면 막기
-- 옛 CHECK는 doc_prsl_cfmtn_yn = 1 · elsgn_agre_yn = 1로 비교했다. 칸이 NULL이면 비교 결과가 NULL(모름)이 되고,
-- CHECK는 거짓일 때만 막으므로 최초 서명(INITIAL)에서 확인을 비운 행이 저장됐다. <=> 1은 NULL이면 거짓이라 막는다.
-- 변경 새 차용증(AMENDMENT)은 그대로 두 칸 모두 NULL이어야 한다.
-- 이미 저장된 행 중 새 규칙에 어긋나는 행이 있으면 이 파일은 실패한다(값을 임의로 채우지 않는다). 그때는 그 서명의 근거를 먼저 확인한다.
ALTER TABLE tb_sign_d DROP CONSTRAINT ck_sign_agre,
  ADD CONSTRAINT ck_sign_agre CHECK ((ver_chg_type_cd = 'INITIAL' AND doc_prsl_cfmtn_yn <=> 1 AND elsgn_agre_yn <=> 1) OR (ver_chg_type_cd = 'AMENDMENT' AND doc_prsl_cfmtn_yn IS NULL AND elsgn_agre_yn IS NULL));
