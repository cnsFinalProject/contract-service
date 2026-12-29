package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.UserClient;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ConnectMethod;
import feign.RetryableException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 다른 서비스를 부르는 순서와, 부른 결과에 따라 무엇을 저장하는지 본다 */
@ExtendWith(MockitoExtension.class)
class NegotiationServiceTest {

    private static final Long CONTRACT_ID = 10L;
    private static final Long BORROWER = 2L;
    private static final LocalDate DUE = LocalDate.of(2027, 1, 31);
    private static final OfferProposeRequest OFFER = new OfferProposeRequest(
            1, 100L, DUE, List.of(new OfferProposeRequest.Installment(1, DUE, 100L)), null);
    private static final OfferProposeResponse SENT = new OfferProposeResponse(null, 5, null);

    @Mock
    private NegotiationTransaction transaction;

    @Mock
    private UserClient userClient;

    @InjectMocks
    private NegotiationService service;

    @Test
    void 초대로_연결한_계약이면_보낸_사람의_가린_이름을_알림에_싣는다() {
        given(transaction.checkPropose(CONTRACT_ID, BORROWER, OFFER)).willReturn(ConnectMethod.INVITE);
        given(userClient.getSummary(BORROWER)).willReturn(new UserSummaryResponse("가나다", null, null, null));
        given(transaction.propose(CONTRACT_ID, BORROWER, OFFER, "가*다")).willReturn(SENT);

        assertThat(service.propose(CONTRACT_ID, BORROWER, OFFER)).isSameAs(SENT);
    }

    @Test
    void QR로_만난_계약이면_user를_부르지_않는다() {
        given(transaction.checkPropose(CONTRACT_ID, BORROWER, OFFER)).willReturn(ConnectMethod.QR);
        given(transaction.propose(CONTRACT_ID, BORROWER, OFFER, null)).willReturn(SENT);

        service.propose(CONTRACT_ID, BORROWER, OFFER);

        verifyNoInteractions(userClient);
    }

    @Test
    void user가_답하지_않아도_이름만_빼고_제안을_보낸다() {
        given(transaction.checkPropose(CONTRACT_ID, BORROWER, OFFER)).willReturn(ConnectMethod.INVITE);
        given(transaction.propose(CONTRACT_ID, BORROWER, OFFER, null)).willReturn(SENT);

        given(userClient.getSummary(BORROWER)).willThrow(mock(RetryableException.class));
        assertThat(service.propose(CONTRACT_ID, BORROWER, OFFER)).isSameAs(SENT);

        willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE)).given(userClient).getSummary(BORROWER);
        assertThat(service.propose(CONTRACT_ID, BORROWER, OFFER)).isSameAs(SENT);
    }

    @Test
    void 보낼_수_없는_제안이면_user를_부르지_않는다() {
        given(transaction.checkPropose(CONTRACT_ID, BORROWER, OFFER))
                .willThrow(new BusinessException(CommonErrorCode.INVALID_STATE));

        assertThatThrownBy(() -> service.propose(CONTRACT_ID, BORROWER, OFFER)).isInstanceOf(BusinessException.class);

        verifyNoInteractions(userClient);
        verify(transaction, never()).propose(CONTRACT_ID, BORROWER, OFFER, null);
    }
}
