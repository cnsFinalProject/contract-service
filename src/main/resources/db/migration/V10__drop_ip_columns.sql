-- 바로바로 contract_db V10 (2026-12-29) · 쓰지 않는 IP 칸 두 개를 뺀다
-- 연결과 서명에서 IP를 남기지 않기로 했다(기능명세 F-CTR-09). 두 칸에 값을 넣는 코드는 없다.
ALTER TABLE tb_ctpt_idnty_l DROP COLUMN ip_addr;
ALTER TABLE tb_sign_d DROP COLUMN ip_addr;
