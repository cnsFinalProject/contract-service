package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ConnectServiceTest {

    private static final Long USER = 1L;

    @Mock
    private ConnectTransaction connectTransaction;

    @InjectMocks
    private ConnectService service;

    @Test
    void 빌려주는_사람은_QR을_띄운다() {
        JoinResponse opened = new JoinResponse(10L, ContractStatus.WAITING_PEER, "token",
                Instant.parse("2026-12-27T01:00:30Z"), Instant.parse("2026-12-27T01:03:00Z"));
        given(connectTransaction.openByQr(USER)).willReturn(opened);

        assertThat(service.join(USER, new JoinRequest(ConnectMethod.QR, PartyRole.LENDER))).isEqualTo(opened);
    }

    @Test
    void 빌리는_사람은_QR을_띄울_수_없다() {
        assertRejected(new JoinRequest(ConnectMethod.QR, PartyRole.BORROWER), ContractErrorCode.ROLE_NOT_ALLOWED);
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 초대는_아직_받지_않는다(PartyRole role) {
        assertRejected(new JoinRequest(ConnectMethod.INVITE, role), CommonErrorCode.VALIDATION_FAILED);
    }

    private void assertRejected(JoinRequest request, ErrorCode code) {
        assertThatThrownBy(() -> service.join(USER, request)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
        verifyNoInteractions(connectTransaction);
    }
}
