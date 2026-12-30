package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.OfferListResponse;
import com.br.contract.dto.OfferResponse;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferInstallment;
import com.br.contract.entity.OfferStatus;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.OfferInstallmentRepository;
import com.br.contract.repository.OfferRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 협상 기록 조회. 제안을 읽어 협상의 지금 모습과 API Offer를 만든다. 저장(NegotiationTransaction)과 조회(ContractQueryService)가 같이 쓴다 */
@Service
@RequiredArgsConstructor
public class NegotiationQueryService {

    private final ContractRepository contractRepository;
    private final OfferRepository offerRepository;
    private final OfferInstallmentRepository installmentRepository;

    /** API-CTR-17. 상대가 거둔 제안은 있었다는 것도 알리지 않는다 */
    @Transactional(readOnly = true)
    public OfferListResponse getOffers(Long contractId, Long userId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        NegotiationCalculator negotiation = read(contract, null);
        List<OfferResponse> items = toResponses(contract, negotiation, negotiation.visibleTo(userId));
        Offer last = contract.getStatus() == ContractStatus.NEGOTIATING ? null : negotiation.latestKept();
        OfferTermsResponse finalTerms = last == null ? null : items.stream()
                .filter(item -> item.offerId().equals(last.getId())).findFirst().orElseThrow().terms();
        return new OfferListResponse(items, finalTerms);
    }

    /** API-CTR-02 latestOffer. 상대가 거둔 제안이면 거뒀다는 것만 알린다. 첫 제안 전이면 null */
    OfferResponse latestOfferFor(Contract contract, NegotiationCalculator negotiation, Long userId) {
        Offer latest = negotiation.latest();
        if (latest == null) {
            return null;
        }
        OfferResponse response = toResponse(contract, negotiation, latest);
        boolean withdrawnByPeer = latest.getStatus() == OfferStatus.WITHDRAWN
                && !latest.getProposerId().equals(userId);
        return withdrawnByPeer ? response.withoutContent() : response;
    }

    /** 목록에 쓸 여러 계약의 협상을 계약마다 읽지 않고 한 번에 읽는다. 답 기한은 계산할 수 없다 */
    Map<Long, NegotiationCalculator> readAll(List<Contract> contracts) {
        Map<Long, List<Offer>> offers = offerRepository
                .findByContractIdInOrderBySequence(contracts.stream().map(Contract::getId).toList()).stream()
                .collect(Collectors.groupingBy(Offer::getContractId));
        return contracts.stream().distinct().collect(Collectors.toMap(Contract::getId,
                contract -> new NegotiationCalculator(contract.getLenderId(), contract.getBorrowerId(), null,
                        offers.getOrDefault(contract.getId(), List.of()))));
    }

    /** @param startedAt 협상이 시작된 시각(PeerLink.connectedAt) */
    NegotiationCalculator read(Contract contract, Instant startedAt) {
        return new NegotiationCalculator(contract.getLenderId(), contract.getBorrowerId(), startedAt,
                offerRepository.findByContractIdOrderBySequence(contract.getId()));
    }

    /** 제안 하나를 바뀐 칸과 함께 준다 */
    OfferResponse toResponse(Contract contract, NegotiationCalculator negotiation, Offer offer) {
        return toResponses(contract, negotiation, List.of(offer)).getFirst();
    }

    /** 회차는 앞 제안의 것까지 한 번에 읽는다 */
    List<OfferResponse> toResponses(Contract contract, NegotiationCalculator negotiation, List<Offer> offers) {
        List<Long> offerIds = offers.stream()
                .flatMap(offer -> Stream.of(offer, negotiation.previousOf(offer)))
                .filter(offer -> offer != null)
                .map(Offer::getId).distinct().toList();
        Map<Long, List<OfferInstallment>> installments = installmentRepository
                .findByOfferIdInOrderByOfferIdAscSeqAsc(offerIds).stream()
                .collect(Collectors.groupingBy(OfferInstallment::getOfferId));
        return offers.stream().map(offer -> {
            Offer previous = negotiation.previousOf(offer);
            OfferTermsResponse terms = terms(offer, installments);
            return new OfferResponse(offer.getId(), negotiation.roundOf(offer), contract.roleOf(offer.getProposerId()),
                    terms, offer.getMessage(),
                    NegotiationCalculator.changedFields(previous == null ? null : terms(previous, installments), terms),
                    offer.getStatus(), offer.getCreatedAt().truncatedTo(ChronoUnit.MILLIS),
                    // 제안은 답하거나 거둘 때 한 번만 바뀐다
                    offer.getStatus() == OfferStatus.PROPOSED
                            ? null : offer.getUpdatedAt().truncatedTo(ChronoUnit.MILLIS));
        }).toList();
    }

    private static OfferTermsResponse terms(Offer offer, Map<Long, List<OfferInstallment>> installments) {
        return new OfferTermsResponse(offer.getAmount(), offer.getDueDate(),
                installments.get(offer.getId()).stream()
                        .map(i -> new OfferTermsResponse.Installment(i.getSeq(), i.getDueDate(), i.getAmount()))
                        .toList());
    }
}
