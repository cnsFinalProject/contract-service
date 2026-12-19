-- 바로바로 contract_db V7 (2026-12-19) · 완납(COMPLETED)이면 완납 시각이 반드시 있게 막기
-- 계약 목록(API-CTR-01)의 끝난 계약은 완납 시각(cmptn_dt)으로 정렬하고 커서를 만든다. 완납인데 시각이 비면
-- 끝난 시각이 null이 되어 순서가 어긋나고 커서를 만들 수 없다. 취소 시각(ck_ctrt_rtrcn)과 같은 방식으로 묶는다.
-- 완납이 아닌데 시각이 있는 행도 막는다.
-- 이미 저장된 행 중 새 규칙에 어긋나는 행이 있으면 이 파일은 실패한다(값을 임의로 채우지 않는다). 그때는 그 계약의 완납 기록을 먼저 확인한다.
ALTER TABLE tb_ctrt_m
  ADD CONSTRAINT ck_ctrt_cmptn CHECK ((stts_cd = 'COMPLETED') = (cmptn_dt IS NOT NULL));
