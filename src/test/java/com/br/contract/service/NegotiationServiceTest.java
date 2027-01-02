package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.br.common.client.InternalApiException;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.DocumentClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.OfferAgreeRequest;
import com.br.contract.dto.OfferAgreeResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.dto.OriginalDocumentResponse;
import com.br.contract.dto.UserPhoneResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.service.NegotiationTransaction.Agreement;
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
    private static final Long LENDER = 1L;
    private static final Long BORROWER = 2L;
    private static final LocalDate DUE = LocalDate.of(2027, 1, 31);
    private static final OfferProposeRequest OFFER = new OfferProposeRequest(
            1, 100L, DUE, List.of(new OfferProposeRequest.Installment(1, DUE, 100L)), null);
    private static final OfferProposeResponse SENT = new OfferProposeResponse(null, 5, null);

    private static final LocalDate BIRTH = LocalDate.of(1999, 3, 5);
    private static final OfferTermsResponse TERMS = new OfferTermsResponse(
            100, DUE, List.of(new OfferTermsResponse.Installment(1, DUE, 100)));
    private static final OfferAgreeRequest AGREE = new OfferAgreeRequest(2, 5L);
    private static final Agreement AGREEMENT = new Agreement(LENDER, BORROWER, "L-20261229-0010", TERMS);

    @Mock
    private NegotiationTransaction transaction;

    @Mock
    private UserClient userClient;

    @Mock
    private DocumentClient documentClient;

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

    @Test
    void 합의하면_두_사람의_정보로_원문을_만들고_그_지문을_저장한다() {
        given(transaction.checkAgree(CONTRACT_ID, LENDER, AGREE)).willReturn(AGREEMENT);
        given(userClient.getSummary(LENDER)).willReturn(new UserSummaryResponse("가짜하나", BIRTH, null, null));
        given(userClient.getSummary(BORROWER)).willReturn(new UserSummaryResponse("가짜둘", BIRTH, null, null));
        given(userClient.getPhone(LENDER)).willReturn(new UserPhoneResponse("01000000001"));
        given(userClient.getPhone(BORROWER)).willReturn(new UserPhoneResponse("0110000002"));
        given(documentClient.createOriginal(new OriginalDocumentCreateRequest(
                CONTRACT_ID, "L-20261229-0010", 1, "ORIGINAL", 5L, null, null,
                new OriginalDocumentCreateRequest.Parties(
                        new OriginalDocumentCreateRequest.Party(LENDER, "가짜하나", BIRTH, "010-0000-0001"),
                        new OriginalDocumentCreateRequest.Party(BORROWER, "가짜둘", BIRTH, "011-000-0002")),
                new OriginalDocumentCreateRequest.Terms(100,
                        List.of(new OriginalDocumentCreateRequest.Installment("1", DUE, 100))))))
                .willReturn(new OriginalDocumentResponse("hash"));
        var agreed = new OfferAgreeResponse(ContractStatus.SIGNING, "L-20261229-0010", TERMS);
        given(transaction.agree(CONTRACT_ID, LENDER, AGREE, AGREEMENT, "hash")).willReturn(agreed);

        assertThat(service.agree(CONTRACT_ID, LENDER, AGREE)).isSameAs(agreed);
    }

    @Test
    void 원문을_만들지_못하면_저장하지_않는다() {
        given(transaction.checkAgree(CONTRACT_ID, LENDER, AGREE)).willReturn(AGREEMENT);
        given(userClient.getSummary(any())).willReturn(new UserSummaryResponse("가짜", BIRTH, null, null));
        given(userClient.getPhone(any())).willReturn(new UserPhoneResponse("01000000001"));

        // 멈췄으면 그대로 503으로 나간다
        given(documentClient.createOriginal(any())).willThrow(mock(RetryableException.class));
        assertThatThrownBy(() -> service.agree(CONTRACT_ID, LENDER, AGREE)).isInstanceOf(RetryableException.class);
        // 다른 서비스의 4xx는 앱의 잘못이 아니라 500이다
        willThrow(mock(InternalApiException.class)).given(documentClient).createOriginal(any());
        assertThatThrownBy(() -> service.agree(CONTRACT_ID, LENDER, AGREE)).isInstanceOf(IllegalStateException.class);
        willThrow(mock(InternalApiException.class)).given(userClient).getPhone(any());
        assertThatThrownBy(() -> service.agree(CONTRACT_ID, LENDER, AGREE)).isInstanceOf(IllegalStateException.class);

        verify(transaction, never()).agree(any(), any(), any(), any(), any());
    }
}
