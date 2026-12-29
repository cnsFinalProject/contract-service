package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.Invite;
import com.br.contract.entity.InviteStatus;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

    @Autowired
    private EntityManager entityManager;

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

    @Test
    void 보낸_초대는_SENT로_저장되고_받은_사람은_이_행에만_있다() {
        long linkId = insertOpenLink();
        Instant expiresAt = Instant.parse("2026-12-27T01:05:00.123Z");

        var sent = inviteRepository.saveAndFlush(Invite.send(linkId, 1L, 2L, expiresAt));
        entityManager.clear();

        var invite = inviteRepository.findById(sent.getId()).orElseThrow();
        assertThat(invite.getSenderId()).isEqualTo(1L);
        assertThat(invite.getReceiverId()).isEqualTo(2L);
        assertThat(invite.getStatus()).isEqualTo(InviteStatus.SENT);
        assertThat(invite.getExpiresAt()).isEqualTo(expiresAt);
        assertThat(invite.getOpenedAt()).isNull();
        assertThat(invite.getEndedAt()).isNull();
        // 수락 전에는 연결의 상대가 비어 있다
        assertThat(jdbc.queryForObject("select ctpt_sn from tb_ctpt_lnkg_t where sn = ?", Long.class, linkId))
                .isNull();
    }

    @Test
    void 처음_열_때만_OPENED가_되고_다시_열어도_처음_연_시각이_남는다() {
        long inviteId = insertSentInvite();
        Instant first = Instant.parse("2026-12-27T01:03:00.100Z");

        assertThat(inviteRepository.open(inviteId, first, "MBR:2")).isEqualTo(1);
        assertThat(inviteRepository.open(inviteId, first.plusSeconds(30), "MBR:2")).isZero();

        var invite = inviteRepository.findById(inviteId).orElseThrow();
        assertThat(invite.getStatus()).isEqualTo(InviteStatus.OPENED);
        assertThat(invite.getOpenedAt()).isEqualTo(first);
        assertThat(invite.getUpdatedBy()).isEqualTo("MBR:2");
    }

    @Test
    void 연_초대만_수락할_수_있고_연_시각은_남는다() {
        long sent = insertSentInvite();
        long opened = insertSentInvite();
        Instant openedAt = Instant.parse("2026-12-27T01:03:00.100Z");
        Instant acceptedAt = Instant.parse("2026-12-27T01:04:00.200Z");
        inviteRepository.open(opened, openedAt, "MBR:2");

        assertThat(inviteRepository.accept(sent, acceptedAt, "MBR:2")).isZero();
        assertThat(inviteRepository.accept(opened, acceptedAt, "MBR:2")).isEqualTo(1);
        assertThat(inviteRepository.accept(opened, acceptedAt.plusSeconds(1), "MBR:2")).isZero();

        var invite = inviteRepository.findById(opened).orElseThrow();
        assertThat(invite.getStatus()).isEqualTo(InviteStatus.ACCEPTED);
        assertThat(invite.getOpenedAt()).isEqualTo(openedAt);
        assertThat(invite.getEndedAt()).isEqualTo(acceptedAt);
        assertThat(inviteRepository.findById(sent).orElseThrow().getStatus()).isEqualTo(InviteStatus.SENT);
    }

    @ParameterizedTest
    @EnumSource(value = InviteStatus.class, names = {"DECLINED", "WITHDRAWN", "EXPIRED"})
    void 수락_없이_끝나면_연_시각은_그대로_두고_끝난_시각을_남긴다(InviteStatus to) {
        long sent = insertSentInvite();
        long opened = insertSentInvite();
        Instant openedAt = Instant.parse("2026-12-27T01:03:00.100Z");
        Instant endedAt = Instant.parse("2026-12-27T01:04:00.200Z");
        inviteRepository.open(opened, openedAt, "MBR:2");

        assertThat(inviteRepository.close(sent, to, endedAt, "MBR:1")).isEqualTo(1);
        assertThat(inviteRepository.close(opened, to, endedAt, "MBR:1")).isEqualTo(1);

        assertThat(inviteRepository.findById(sent).orElseThrow().getOpenedAt()).isNull();
        var invite = inviteRepository.findById(opened).orElseThrow();
        assertThat(invite.getStatus()).isEqualTo(to);
        assertThat(invite.getOpenedAt()).isEqualTo(openedAt);
        assertThat(invite.getEndedAt()).isEqualTo(endedAt);
        assertThat(invite.getUpdatedBy()).isEqualTo("MBR:1");
    }

    @Test
    void 끝난_초대는_다시_바뀌지_않는다() {
        long inviteId = insertSentInvite();
        Instant now = Instant.parse("2026-12-27T01:04:00.200Z");
        inviteRepository.open(inviteId, now, "MBR:2");
        inviteRepository.accept(inviteId, now, "MBR:2");

        assertThat(inviteRepository.open(inviteId, now, "MBR:2")).isZero();
        assertThat(inviteRepository.close(inviteId, InviteStatus.WITHDRAWN, now, "MBR:1")).isZero();
        assertThat(inviteRepository.findById(inviteId).orElseThrow().getStatus()).isEqualTo(InviteStatus.ACCEPTED);
    }

    private long insertOpenLink() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                + " values (1, 'LENDER', 'INVITE', 'OPEN')");
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }

    private long insertSentInvite() {
        insertInvite(insertOpenLink(), "2026-12-27 01:05:00");
        return jdbc.queryForObject("select last_insert_id()", Long.class);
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
