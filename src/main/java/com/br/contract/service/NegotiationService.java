package com.br.contract.service;

import com.br.common.client.InternalApiException;
import com.br.common.error.BusinessException;
import com.br.contract.client.DocumentClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.ContractEndRequest;
import com.br.contract.dto.ContractEndResponse;
import com.br.contract.dto.OfferAgreeRequest;
import com.br.contract.dto.OfferAgreeResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.dto.OfferWithdrawRequest;
import com.br.contract.dto.OfferWithdrawResponse;
import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractVersion;
import com.br.contract.util.NameMask;
import feign.FeignException;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 조건 협상. 다른 서비스를 부르고 응답을 만든다. 저장은 NegotiationTransaction이 한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class NegotiationService {

    private final NegotiationTransaction negotiationTransaction;
    private final UserClient userClient;
    private final DocumentClient documentClient;

    /** API-CTR-15. 보낼 수 있는 제안인지 먼저 보고, 알림에 쓸 이름을 받은 뒤에 저장한다 */
    public OfferProposeResponse propose(Long contractId, Long userId, OfferProposeRequest request) {
        ConnectMethod method = negotiationTransaction.checkPropose(contractId, userId, request);
        // 초대로 연결한 계약만 상대 알림함에 남아 이름이 필요하다
        String proposerNameMasked = method == ConnectMethod.INVITE ? maskedNameOf(userId) : null;
        return negotiationTransaction.propose(contractId, userId, request, proposerNameMasked);
    }

    /** API-CTR-16 */
    public OfferWithdrawResponse withdraw(Long contractId, Long offerId, Long userId, OfferWithdrawRequest request) {
        return negotiationTransaction.withdraw(contractId, offerId, userId, request.version());
    }

    /** API-CTR-18. 원문을 만든 뒤에만 서명 단계로 바꾼다. 먼저 바꾸면 서명 화면을 연 사람이 원문을 찾지 못한다 */
    public OfferAgreeResponse agree(Long contractId, Long userId, OfferAgreeRequest request) {
        NegotiationTransaction.Agreement agreement = negotiationTransaction.checkAgree(contractId, userId, request);
        String docHash = createOriginal(contractId, request.offerId(), agreement);
        return negotiationTransaction.agree(contractId, userId, request, agreement, docHash);
    }

    /** user나 document가 멈추면 503이고 협상은 그대로다. 다시 누르면 같은 제안이라 document가 처음 만든 원문을 준다 */
    private String createOriginal(Long contractId, Long offerId, NegotiationTransaction.Agreement agreement) {
        OfferTermsResponse terms = agreement.terms();
        return createOriginal(contractId, agreement.lenderId(), agreement.borrowerId(), parties ->
                new OriginalDocumentCreateRequest(contractId, agreement.contractNo(), ContractVersion.INITIAL_VERSION,
                        "ORIGINAL", offerId, null, null, parties,
                        new OriginalDocumentCreateRequest.Terms(terms.amount(), terms.installments().stream()
                                .map(i -> new OriginalDocumentCreateRequest.Installment(
                                        String.valueOf(i.seq()), i.dueDate(), i.amount())).toList())));
    }

    /** 두 사람의 정보를 user에서 받아 원문을 만들고 지문을 돌려준다. 트랜잭션 밖에서 부른다 */
    String createOriginal(Long contractId, Long lenderId, Long borrowerId,
            Function<OriginalDocumentCreateRequest.Parties, OriginalDocumentCreateRequest> requestOf) {
        try {
            return documentClient.createOriginal(requestOf.apply(new OriginalDocumentCreateRequest.Parties(
                    partyOf(lenderId), partyOf(borrowerId)))).docHash();
        } catch (InternalApiException e) {
            // 앱의 요청이 틀린 것이 아니다. 그대로 두면 다른 서비스의 4xx 코드가 앱에 나간다
            throw new IllegalStateException("차용증 원문을 만들지 못함 contractId=" + contractId, e);
        }
    }

    private OriginalDocumentCreateRequest.Party partyOf(Long userId) {
        UserSummaryResponse user = userClient.getSummary(userId);
        // user는 하이픈 없이 주고 document는 받은 글자를 그대로 찍는다
        String phone = userClient.getPhone(userId).phone().replaceFirst("^(\\d{3})(\\d{3,4})(\\d{4})$", "$1-$2-$3");
        return new OriginalDocumentCreateRequest.Party(userId, user.name(), user.birthDate(), phone);
    }

    /** API-CTR-19 */
    public ContractEndResponse end(Long contractId, Long userId, ContractEndRequest request) {
        return negotiationTransaction.end(contractId, userId, request.reason(), request.version());
    }

    /** 이름은 알림 문구에만 쓴다. 받지 못해도 제안은 보내고, 문구는 이름 대신 「상대」로 나간다 */
    private String maskedNameOf(Long userId) {
        try {
            return NameMask.mask(userClient.getSummary(userId).name());
        } catch (BusinessException | FeignException e) {
            // 예외 메시지에는 호출 주소가 들어 있어 종류만 남긴다
            log.warn("제안 알림에 쓸 이름을 받지 못함 cause={}", e.getClass().getSimpleName());
            return null;
        }
    }
}
