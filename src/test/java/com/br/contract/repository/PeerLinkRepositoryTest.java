package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerLink;
import com.br.contract.entity.PeerLinkStatus;
import jakarta.persistence.EntityManager;
import java.time.Duration;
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

    @Autowired
    private EntityManager entityManager;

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

    @Test
    void QR로_연_연결은_상대_없이_열려_있고_만료_시각은_다시_읽어도_같다() {
        var opened = peerLinkRepository.saveAndFlush(PeerLink.openByQr(1L));
        entityManager.clear();

        var link = peerLinkRepository.findById(opened.getId()).orElseThrow();
        assertThat(link.getRequesterId()).isEqualTo(1L);
        assertThat(link.getRequesterRole()).isEqualTo(PartyRole.LENDER);
        assertThat(link.getMethod()).isEqualTo(ConnectMethod.QR);
        assertThat(link.getStatus()).isEqualTo(PeerLinkStatus.OPEN);
        assertThat(link.getPeerId()).isNull();
        assertThat(link.qrExpiresAt())
                .isEqualTo(opened.qrExpiresAt())
                .isEqualTo(link.getCreatedAt().plus(Duration.ofMinutes(3)));
    }

    @Test
    void 상대가_찍으면_상대가_채워지고_두_사람이_확인하면_시각이_남는다() {
        long linkId = insertOpenLink();
        Instant connectedAt = Instant.parse("2026-12-27T01:02:03.456Z");

        assertThat(peerLinkRepository.pair(linkId, 2L, "MBR:2")).isEqualTo(1);

        var paired = peerLinkRepository.findById(linkId).orElseThrow();
        assertThat(paired.getRequesterRole()).isEqualTo(PartyRole.LENDER);
        assertThat(paired.getStatus()).isEqualTo(PeerLinkStatus.PAIRED);
        assertThat(paired.getPeerId()).isEqualTo(2L);
        assertThat(paired.getUpdatedBy()).isEqualTo("MBR:2");

        assertThat(peerLinkRepository.confirm(linkId, connectedAt, "MBR:1")).isEqualTo(1);

        var confirmed = peerLinkRepository.findById(linkId).orElseThrow();
        assertThat(confirmed.getStatus()).isEqualTo(PeerLinkStatus.CONFIRMED);
        assertThat(confirmed.getConnectedAt()).isEqualTo(connectedAt);
        assertThat(confirmed.getUpdatedBy()).isEqualTo("MBR:1");
    }

    @Test
    void 상대가_찍기_전에도_찍은_뒤에도_끊을_수_있다() {
        long open = insertOpenLink();
        long paired = insertOpenLink();
        peerLinkRepository.pair(paired, 2L, "MBR:2");

        assertThat(peerLinkRepository.close(open, PeerLinkStatus.CANCELLED, "MBR:1")).isEqualTo(1);
        assertThat(peerLinkRepository.close(paired, PeerLinkStatus.REJECTED, "MBR:1")).isEqualTo(1);

        assertThat(peerLinkRepository.findById(open).orElseThrow().getStatus()).isEqualTo(PeerLinkStatus.CANCELLED);
        var rejected = peerLinkRepository.findById(paired).orElseThrow();
        assertThat(rejected.getStatus()).isEqualTo(PeerLinkStatus.REJECTED);
        assertThat(rejected.getUpdatedBy()).isEqualTo("MBR:1");
    }

    @Test
    void 순서에_맞지_않으면_바뀌지_않는다() {
        long linkId = insertOpenLink();
        assertThat(peerLinkRepository.confirm(linkId, Instant.now(), "MBR:1")).isZero();

        peerLinkRepository.pair(linkId, 2L, "MBR:2");
        assertThat(peerLinkRepository.pair(linkId, 3L, "MBR:3")).isZero();

        peerLinkRepository.confirm(linkId, Instant.now(), "MBR:1");
        assertThat(peerLinkRepository.close(linkId, PeerLinkStatus.CANCELLED, "MBR:1")).isZero();

        var link = peerLinkRepository.findById(linkId).orElseThrow();
        assertThat(link.getStatus()).isEqualTo(PeerLinkStatus.CONFIRMED);
        assertThat(link.getPeerId()).isEqualTo(2L);
    }

    private long insertOpenLink() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                + " values (1, 'LENDER', 'QR', 'OPEN')");
        return lastInsertId();
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
