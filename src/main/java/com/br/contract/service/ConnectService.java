package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.UserClient;
import com.br.contract.dto.CancelConnectRequest;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.ConnectedResponse;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.PeerConfirmResponse;
import com.br.contract.dto.PeerResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.RejectConnectResponse;
import com.br.contract.dto.ScanResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 두 사람의 연결. 요청을 검사하고 다른 서비스를 부른다. 저장은 ConnectTransaction이 한다. */
@Service
@RequiredArgsConstructor
public class ConnectService {

    private final ConnectTransaction connectTransaction;
    private final UserClient userClient;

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

    /**
     * API-CTR-06. 상대 정보를 먼저 받고 나서 연결한다. 연결한 뒤에 부르면 user가 답하지 않을 때
     * 띄운 사람의 화면은 넘어갔는데 찍은 사람은 오류를 본다.
     */
    public ScanResponse scan(String token, Long userId) {
        Contract contract = connectTransaction.findContractToScan(token, userId);
        PeerResponse lender = PeerResponse.forScan(userClient.getSummary(contract.getLenderId()));
        Instant joinedAt = connectTransaction.scan(contract.getId(), token, userId);
        return new ScanResponse(contract.getId(), lender, joinedAt);
    }

    /** API-CTR-07 */
    public PeerConfirmResponse confirm(Long contractId, Long userId, String deviceId) {
        requireDeviceId(deviceId);
        return connectTransaction.confirm(contractId, userId, deviceId);
    }

    /** API-CTR-08 */
    public ConnectedResponse approve(Long contractId, Long userId, String deviceId) {
        requireDeviceId(deviceId);
        return connectTransaction.approve(contractId, userId, deviceId);
    }

    /** API-CTR-09 */
    public RejectConnectResponse reject(Long contractId, Long userId, String deviceId) {
        requireDeviceId(deviceId);
        return connectTransaction.reject(contractId, userId, deviceId);
    }

    /** API-CTR-10 */
    public CancelConnectResponse cancel(Long contractId, Long userId, CancelConnectRequest request) {
        return connectTransaction.cancel(contractId, userId, request.version());
    }

    /** X-Device-Id 헤더. 앱이 모든 요청에 싣고, DB 컬럼은 64자다 */
    private static void requireDeviceId(String deviceId) {
        if (deviceId == null || deviceId.isBlank() || deviceId.length() > 64) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
