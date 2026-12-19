package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class InviteRepositoryTest {

    @Autowired
    private InviteRepository inviteRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 그_연결의_가장_최근_초대를_읽는다() {
        long linkId = insertLink();
        insertInvite(linkId, "2026-12-18 01:03:00");
        insertInvite(linkId, "2026-12-18 01:10:00.123");
        insertInvite(insertLink(), "2026-12-18 02:00:00");

        var invite = inviteRepository.findFirstByLinkIdOrderByIdDesc(linkId).orElseThrow();

        // DB에는 UTC로 저장한다
        assertThat(invite.getExpiresAt()).isEqualTo(Instant.parse("2026-12-18T01:10:00.123Z"));
    }

    private long insertLink() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd)"
                + " values (1, 'LENDER', 2, 'INVITE', 'OPEN')");
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }

    private void insertInvite(long linkId, String expiresAt) {
        jdbc.update("insert into tb_rmte_sign_dmnd_t (ctpt_lnkg_sn, sndr_sn, rcvr_sn, stts_cd, expry_dt)"
                + " values (?, 1, 2, 'SENT', ?)", linkId, expiresAt);
    }
}
