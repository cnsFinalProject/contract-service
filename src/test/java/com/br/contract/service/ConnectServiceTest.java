package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.br.common.client.InternalApiException;
import com.br.common.client.RemoteErrorCode;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.contract.client.UserClient;
import com.br.contract.dto.CancelConnectRequest;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.InviteResponse;
import com.br.contract.dto.InviteeResponse;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.PeerResponse;
import com.br.contract.dto.ScanResponse;
import com.br.contract.dto.UserLookupResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ConnectServiceTest {

    private static final Long USER = 1L;
    private static final Long LENDER = 2L;
    private static final Long CONTRACT_ID = 10L;

    @Mock
    private ConnectTransaction connectTransaction;

    @Mock
    private UserClient userClient;

    @InjectMocks
    private ConnectService service;

    @Test
    void 빌려주는_사람은_QR을_띄운다() {
        JoinResponse opened = new JoinResponse(10L, ContractStatus.WAITING_PEER, "token",
                Instant.parse("2026-12-27T01:00:30Z"), Instant.parse("2026-12-27T01:03:00Z"));
        given(connectTransaction.openByQr(USER)).willReturn(opened);

        assertThat(service.join(USER, new JoinRequest(ConnectMethod.QR, PartyRole.LENDER, null))).isEqualTo(opened);
    }

    @Test
    void 빌리는_사람은_QR을_띄울_수_없다() {
        assertRejected(new JoinRequest(ConnectMethod.QR, PartyRole.BORROWER, null), ContractErrorCode.ROLE_NOT_ALLOWED);
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 초대는_상대와_내_이름을_user에서_받은_뒤에_저장한다(PartyRole role) {
        JoinResponse sent = new JoinResponse(10L, ContractStatus.WAITING_PEER, null, null,
                Instant.parse("2026-12-27T01:03:00Z"));
        given(userClient.findByLoginId("fake02")).willReturn(new UserLookupResponse(2L, "가*", "5678", "ACTIVE"));
        given(userClient.getSummary(USER))
                .willReturn(new UserSummaryResponse("가나다", LocalDate.of(1999, 3, 5), "010-****-1234", "fake01"));
        given(connectTransaction.sendInvite(USER, role, 2L, "가*다")).willReturn(sent);

        assertThat(service.join(USER, new JoinRequest(ConnectMethod.INVITE, role, "fake02"))).isEqualTo(sent);
    }

    @Test
    void 초대할_수_없는_상대거나_내_이름을_받지_못하면_저장하지_않는다() {
        given(userClient.findByLoginId("fake01")).willReturn(new UserLookupResponse(USER, "가*", "1234", "ACTIVE"));
        given(userClient.findByLoginId("fake02")).willReturn(new UserLookupResponse(2L, "가*", "5678", "ACTIVE"));
        given(userClient.findByLoginId("fake03")).willReturn(new UserLookupResponse(3L, null, null, "PENDING"));
        given(userClient.getSummary(USER)).willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE));

        assertRejected(invite(null), CommonErrorCode.VALIDATION_FAILED);
        assertRejected(invite("fake01"), ContractErrorCode.SELF_INVITE);
        assertRejected(invite("fake03"), ContractErrorCode.INVITEE_NOT_FOUND);
        assertRejected(invite("fake02"), CommonErrorCode.UPSTREAM_UNAVAILABLE);
    }

    private static JoinRequest invite(String loginId) {
        return new JoinRequest(ConnectMethod.INVITE, PartyRole.LENDER, loginId);
    }

    @Test
    void 아이디로_찾은_상대의_이름_일부와_번호_뒷자리를_준다() {
        given(userClient.findByLoginId("fake02")).willReturn(new UserLookupResponse(2L, "가*", "5678", "ACTIVE"));

        // 앞뒤 공백은 떼고 찾는다
        assertThat(service.findInvitee(USER, " fake02 ")).isEqualTo(new InviteeResponse("가*", "5678"));
    }

    @Test
    void 없는_아이디는_INVITEE_NOT_FOUND고_user의_다른_오류는_그대로_나간다() {
        given(userClient.findByLoginId("nobody")).willThrow(userError("NOT_FOUND", HttpStatus.NOT_FOUND));
        given(userClient.findByLoginId("fake02")).willThrow(userError("FORBIDDEN", HttpStatus.FORBIDDEN));

        assertInviteeRejected("nobody", ContractErrorCode.INVITEE_NOT_FOUND);
        assertThatThrownBy(() -> service.findInvitee(USER, "fake02")).isInstanceOfSatisfying(
                InternalApiException.class, e -> assertThat(e.is("FORBIDDEN")).isTrue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "SUSPENDED", "WITHDRAWN"})
    void 가입을_마치지_않았거나_정지_탈퇴한_회원도_INVITEE_NOT_FOUND다(String memberStatus) {
        given(userClient.findByLoginId("fake02")).willReturn(new UserLookupResponse(2L, null, null, memberStatus));

        assertInviteeRejected("fake02", ContractErrorCode.INVITEE_NOT_FOUND);
    }

    @Test
    void 내_아이디는_SELF_INVITE다() {
        given(userClient.findByLoginId("fake01")).willReturn(new UserLookupResponse(USER, "가*", "1234", "ACTIVE"));

        assertInviteeRejected("fake01", ContractErrorCode.SELF_INVITE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "@fake02", "abc", "Fake02", "../7/summary", "fake02/summary",
            "a12345678901234567890"})
    void 아이디_모양이_아니면_user를_부르지_않고_400이다(String loginId) {
        assertInviteeRejected(loginId, CommonErrorCode.VALIDATION_FAILED);
        verifyNoInteractions(userClient);
    }

    private void assertInviteeRejected(String loginId, ErrorCode code) {
        assertThatThrownBy(() -> service.findInvitee(USER, loginId)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private static InternalApiException userError(String code, HttpStatus status) {
        return new InternalApiException(new RemoteErrorCode(code, status, "user가 준 문장"), Map.of());
    }

    @Test
    void 초대를_열_때는_보낸_사람_정보를_받은_뒤에_열었다고_남긴다() {
        Instant expiresAt = Instant.parse("2026-12-27T01:03:00Z");
        given(connectTransaction.findInviteSender(CONTRACT_ID, USER)).willReturn(LENDER);
        given(userClient.getSummary(LENDER))
                .willReturn(new UserSummaryResponse("가짜이름", LocalDate.of(1999, 3, 5), "010-****-5678", "fake01"));
        given(connectTransaction.openInvite(CONTRACT_ID, USER))
                .willReturn(new ConnectTransaction.OpenedInvite(PartyRole.BORROWER, expiresAt));

        // 보낸 사람은 이름과 휴대폰 일부만 준다
        assertThat(service.getInvite(CONTRACT_ID, USER)).isEqualTo(new InviteResponse(
                new PeerResponse("가짜이름", null, null, null, "010-****-5678"), PartyRole.BORROWER, expiresAt));
    }

    @Test
    void 보낸_사람_정보를_받지_못하면_초대를_열었다고_남기지_않는다() {
        given(connectTransaction.findInviteSender(CONTRACT_ID, USER)).willReturn(LENDER);
        given(userClient.getSummary(LENDER)).willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE));

        assertThatThrownBy(() -> service.getInvite(CONTRACT_ID, USER)).isInstanceOf(BusinessException.class);
        verify(connectTransaction, never()).openInvite(any(), any());
    }

    @Test
    void 찍으면_띄운_사람의_정보를_가려서_준다() {
        Instant joinedAt = Instant.parse("2026-12-27T01:00:10Z");
        given(connectTransaction.findContractToScan("token", USER)).willReturn(contract());
        given(userClient.getSummary(LENDER))
                .willReturn(new UserSummaryResponse("가짜이름", LocalDate.of(1999, 3, 5), "010-****-5678", "fake01"));
        given(connectTransaction.scan(CONTRACT_ID, "token", USER)).willReturn(joinedAt);

        assertThat(service.scan("token", USER)).isEqualTo(new ScanResponse(
                CONTRACT_ID, new PeerResponse("가짜이름", null, "1999.03.**", null, "010-****-5678"), joinedAt));
    }

    @Test
    void user가_비운_값은_비운_채로_준다() {
        given(connectTransaction.findContractToScan("token", USER)).willReturn(contract());
        given(userClient.getSummary(LENDER)).willReturn(new UserSummaryResponse(null, null, null, null));

        assertThat(service.scan("token", USER).peer()).isEqualTo(new PeerResponse(null, null, null, null, null));
    }

    @Test
    void user가_답하지_않으면_연결하지_않는다() {
        given(connectTransaction.findContractToScan("token", USER)).willReturn(contract());
        given(userClient.getSummary(LENDER))
                .willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE));

        assertThatThrownBy(() -> service.scan("token", USER)).isInstanceOf(BusinessException.class);

        verify(connectTransaction, never()).scan(any(), any(), any());
    }

    @Test
    void 찍을_수_없는_QR이면_user를_부르지_않는다() {
        given(connectTransaction.findContractToScan("token", USER))
                .willThrow(new BusinessException(ContractErrorCode.JOIN_EXPIRED));

        assertThatThrownBy(() -> service.scan("token", USER)).isInstanceOf(BusinessException.class);

        verifyNoInteractions(userClient);
    }

    @Test
    void 연결을_끊을_때_앱이_읽은_version을_넘긴다() {
        var cancelled = new CancelConnectResponse(ContractStatus.CANCELLED, EndReason.CONNECT_CANCELLED);
        given(connectTransaction.cancel(CONTRACT_ID, USER, 1)).willReturn(cancelled);

        assertThat(service.cancel(CONTRACT_ID, USER, new CancelConnectRequest(1))).isEqualTo(cancelled);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "12345678901234567890123456789012345678901234567890123456789012345"})
    void 기기_번호가_없거나_너무_길면_답을_받지_않는다(String deviceId) {
        for (ThrowingCallable call : List.<ThrowingCallable>of(
                () -> service.confirm(CONTRACT_ID, USER, deviceId),
                () -> service.approve(CONTRACT_ID, USER, deviceId),
                () -> service.reject(CONTRACT_ID, USER, deviceId))) {
            assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        }
        verifyNoInteractions(connectTransaction);
    }

    @Test
    void 기기_번호는_64자까지_받는다() {
        String deviceId = "d".repeat(64);

        service.confirm(CONTRACT_ID, USER, deviceId);

        verify(connectTransaction).confirm(CONTRACT_ID, USER, deviceId);
    }

    private static Contract contract() {
        Contract contract = Contract.openByQr(20L, LENDER);
        ReflectionTestUtils.setField(contract, "id", CONTRACT_ID);
        return contract;
    }

    private void assertRejected(JoinRequest request, ErrorCode code) {
        assertThatThrownBy(() -> service.join(USER, request)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
        verifyNoInteractions(connectTransaction);
    }
}
