package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.ConnectMethod;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class PeerLinkRepositoryTest {

    @Autowired
    private PeerLinkRepository peerLinkRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 확인이_끝난_초대_연결을_읽는다() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (1, 'LENDER', 2, 'INVITE', 'CONFIRMED', '2026-12-18 01:02:03.456')");

        var link = peerLinkRepository.findById(lastInsertId()).orElseThrow();

        assertThat(link.getRequesterId()).isEqualTo(1L);
        assertThat(link.getMethod()).isEqualTo(ConnectMethod.INVITE);
        // DB에는 UTC로 저장한다
        assertThat(link.getConnectedAt()).isEqualTo(Instant.parse("2026-12-18T01:02:03.456Z"));
        assertThat(link.getCreatedAt()).isNotNull();
    }

    @Test
    void 상대를_기다리는_QR_연결은_연결된_시각이_없다() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                + " values (1, 'LENDER', 'QR', 'OPEN')");

        var link = peerLinkRepository.findById(lastInsertId()).orElseThrow();

        assertThat(link.getMethod()).isEqualTo(ConnectMethod.QR);
        assertThat(link.getConnectedAt()).isNull();
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
