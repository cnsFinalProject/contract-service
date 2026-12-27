package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.UserClient;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.PeerResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContractDetailServiceTest {

    private static final Long CONTRACT_ID = 10L;
    private static final Long USER = 1L;
    private static final Long PEER = 2L;
    private static final LocalDate BIRTH_DATE = LocalDate.of(1999, 3, 5);

    @Mock
    private ContractQueryService contractQueryService;

    @Mock
    private UserClient userClient;

    @InjectMocks
    private ContractDetailService service;

    @ParameterizedTest
    @EnumSource(value = ContractStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "SIGNING")
    void 상대의_생년월일은_일을_가려서_준다(ContractStatus status) {
        givenDetail(status, PEER);
        given(userClient.getSummary(PEER)).willReturn(summary());

        assertThat(service.getDetail(CONTRACT_ID, USER).peer())
                .isEqualTo(new PeerResponse("가짜이름", "fake01", "1999.03.**", null, "010-****-5678"));
    }

    @ParameterizedTest
    @EnumSource(value = EndReason.class, names = "CONNECT_.*", mode = EnumSource.Mode.MATCH_ALL)
    void QR_연결이_끊긴_뒤에는_이름만_준다(EndReason endReason) {
        givenDetail(ContractStatus.CANCELLED, endReason, PEER);
        given(userClient.getSummary(PEER)).willReturn(summary());

        assertThat(service.getDetail(CONTRACT_ID, USER).peer())
                .isEqualTo(new PeerResponse("가짜이름", null, null, null, null));
    }

    @ParameterizedTest
    @EnumSource(value = EndReason.class, names = "CONNECT_.*", mode = EnumSource.Mode.MATCH_NONE)
    void 다른_이유로_끝났으면_상대_정보를_그대로_준다(EndReason endReason) {
        givenDetail(ContractStatus.CANCELLED, endReason, PEER);
        given(userClient.getSummary(PEER)).willReturn(summary());

        assertThat(service.getDetail(CONTRACT_ID, USER).peer().loginId()).isEqualTo("fake01");
    }

    @Test
    void 서명_전_확인_화면에서만_생년월일_전체를_준다() {
        givenDetail(ContractStatus.SIGNING, PEER);
        given(userClient.getSummary(PEER)).willReturn(summary());

        assertThat(service.getDetail(CONTRACT_ID, USER).peer().birthDate()).isEqualTo(BIRTH_DATE);
    }

    @Test
    void 상대_정보_말고_다른_필드는_그대로_준다() {
        ContractDetailResponse read = ContractDetailResponse.builder().contractId(CONTRACT_ID)
                .status(ContractStatus.NEGOTIATING).version(3).firstWithPeer(true)
                .joinedAt(Instant.parse("2026-12-18T01:00:00Z")).build();
        given(contractQueryService.getDetail(CONTRACT_ID, USER))
                .willReturn(new ContractQueryService.Detail(read, PEER, false));
        given(userClient.getSummary(PEER)).willReturn(summary());

        ContractDetailResponse detail = service.getDetail(CONTRACT_ID, USER);

        assertThat(detail.toBuilder().peer(null).build()).isEqualTo(read);
    }

    @Test
    void 상대가_없으면_user를_부르지_않는다() {
        givenDetail(ContractStatus.WAITING_PEER, null);

        var detail = service.getDetail(CONTRACT_ID, USER);

        assertThat(detail.contractId()).isEqualTo(CONTRACT_ID);
        assertThat(detail.peer()).isNull();
        verifyNoInteractions(userClient);
    }

    @Test
    void user가_답하지_않으면_상세도_주지_않는다() {
        givenDetail(ContractStatus.NEGOTIATING, PEER);
        given(userClient.getSummary(PEER))
                .willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE));

        assertThatThrownBy(() -> service.getDetail(CONTRACT_ID, USER)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 아직_수락하지_않은_초대_대상은_이름_일부와_아이디만_준다() {
        given(contractQueryService.getDetail(CONTRACT_ID, USER)).willReturn(new ContractQueryService.Detail(
                ContractDetailResponse.builder().contractId(CONTRACT_ID).status(ContractStatus.WAITING_PEER).build(),
                PEER, true));
        given(userClient.getSummary(PEER))
                .willReturn(new UserSummaryResponse("가나다", BIRTH_DATE, "010-****-5678", "fake01"));

        assertThat(service.getDetail(CONTRACT_ID, USER).peer())
                .isEqualTo(new PeerResponse("가*다", "fake01", null, null, null));
    }

    private void givenDetail(ContractStatus status, Long peerId) {
        givenDetail(status, null, peerId);
    }

    private void givenDetail(ContractStatus status, EndReason endReason, Long peerId) {
        given(contractQueryService.getDetail(CONTRACT_ID, USER)).willReturn(new ContractQueryService.Detail(
                ContractDetailResponse.builder().contractId(CONTRACT_ID).status(status).endReason(endReason).build(), peerId, false));
    }

    private static UserSummaryResponse summary() {
        return new UserSummaryResponse("가짜이름", BIRTH_DATE, "010-****-5678", "fake01");
    }
}
