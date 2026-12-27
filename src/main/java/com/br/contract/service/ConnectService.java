package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.PartyRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 두 사람의 연결. 요청을 검사하고 다른 서비스를 부른다. 저장은 ConnectTransaction이 한다. */
@Service
@RequiredArgsConstructor
public class ConnectService {

    private final ConnectTransaction connectTransaction;

    /** API-CTR-04. TODO(3.3.2.2): 초대(INVITE)를 받는다 */
    public JoinResponse join(Long userId, JoinRequest request) {
        if (request.method() != ConnectMethod.QR) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        if (request.myRole() != PartyRole.LENDER) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED);
        }
        return connectTransaction.openByQr(userId);
    }

    /** API-CTR-05 */
    public QrTokenResponse refreshQr(Long contractId, Long userId) {
        return connectTransaction.refreshQr(contractId, userId);
    }
}
