package com.br.contract.service;

import com.br.contract.client.UserClient;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.PeerResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * API-CTR-02 계약 상세. 계약을 읽는 트랜잭션이 끝난 뒤 user에게 상대 정보를 묻는다.
 * user가 답하지 않으면 503이고, 상대 정보만 비워서 주지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ContractDetailService {

    private final ContractQueryService contractQueryService;
    private final UserClient userClient;

    public ContractDetailResponse getDetail(Long contractId, Long userId) {
        ContractQueryService.Detail detail = contractQueryService.getDetail(contractId, userId);
        if (detail.peerId() == null) {
            return detail.response();
        }
        UserSummaryResponse user = userClient.getSummary(detail.peerId());
        EndReason endReason = detail.response().endReason();
        PeerResponse peer;
        if (detail.invitee()) {
            peer = PeerResponse.forInvitee(user);
        } else if (endReason != null && endReason.isQrConnectEnded()) {
            peer = PeerResponse.nameOnly(user);
        } else {
            peer = PeerResponse.forDetail(user, detail.response().status() == ContractStatus.SIGNING);
        }
        return detail.response().toBuilder().peer(peer).build();
    }
}
