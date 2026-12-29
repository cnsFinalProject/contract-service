package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.contract.client.UserClient;
import com.br.contract.dto.ContractEndRequest;
import com.br.contract.dto.ContractEndResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferWithdrawRequest;
import com.br.contract.dto.OfferWithdrawResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.util.NameMask;
import feign.FeignException;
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
