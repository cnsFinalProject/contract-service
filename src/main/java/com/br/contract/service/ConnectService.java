package com.br.contract.service;

import com.br.common.client.InternalApiException;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.UserClient;
import com.br.contract.dto.CancelConnectRequest;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.ConnectedResponse;
import com.br.contract.dto.DeclineInviteResponse;
import com.br.contract.dto.InviteResponse;
import com.br.contract.dto.InviteeResponse;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.PeerConfirmResponse;
import com.br.contract.dto.PeerResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.RejectConnectResponse;
import com.br.contract.dto.ScanResponse;
import com.br.contract.dto.UserLookupResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.PartyRole;
import com.br.contract.util.NameMask;
import java.time.Instant;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 두 사람의 연결. 요청을 검사하고 다른 서비스를 부른다. 저장은 ConnectTransaction이 한다. */
@Service
@RequiredArgsConstructor
public class ConnectService {

    /** user의 아이디 규칙과 같다. 아이디가 user 주소의 경로에 들어가므로 다른 글자는 부르기 전에 막는다 */
    private static final Pattern LOGIN_ID = Pattern.compile("[a-z0-9]{4,20}");

    private final ConnectTransaction connectTransaction;
    private final UserClient userClient;

    /**
     * API-CTR-04. 초대면 상대와 내 이름을 user에서 받은 뒤에 저장한다. user가 답하지 않으면 남는 것이 없다.
     * gateway가 X-Client-Ip를 덮어쓰는 버전보다 먼저 배포하지 않는다. 앱이 꾸민 IP가 답한 기록에 남는다.
     */
    public JoinResponse join(Long userId, JoinRequest request) {
        if (request.method() == ConnectMethod.INVITE) {
            UserLookupResponse invitee = lookUpInvitee(userId, request.inviteeLoginId());
            // 받은 사람의 알림 문구에 쓴다
            String senderNameMasked = NameMask.mask(userClient.getSummary(userId).name());
            return connectTransaction.sendInvite(userId, request.myRole(), invitee.userId(), senderNameMasked);
        }
        if (request.myRole() != PartyRole.LENDER) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED);
        }
        return connectTransaction.openByQr(userId);
    }

    /** API-CTR-11 */
    public InviteeResponse findInvitee(Long userId, String loginId) {
        UserLookupResponse invitee = lookUpInvitee(userId, loginId);
        return new InviteeResponse(invitee.nameMasked(), invitee.phoneLast4());
    }

    /**
     * 아이디로 초대할 수 있는 회원을 찾는다. 조회와 보내기가 같은 검사를 한다.
     * 없는 아이디와 가입 중이거나 정지, 탈퇴한 회원을 구분하지 않는다. 구분하면 남의 가입 상태가 드러난다.
     */
    private UserLookupResponse lookUpInvitee(Long userId, String loginId) {
        String id = loginId == null ? "" : loginId.strip();
        if (!LOGIN_ID.matcher(id).matches()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        UserLookupResponse found;
        try {
            found = userClient.findByLoginId(id);
        } catch (InternalApiException e) {
            if (e.is("NOT_FOUND")) {
                throw new BusinessException(ContractErrorCode.INVITEE_NOT_FOUND);
            }
            throw e;
        }
        if (userId.equals(found.userId())) {
            throw new BusinessException(ContractErrorCode.SELF_INVITE);
        }
        if (!found.invitable()) {
            throw new BusinessException(ContractErrorCode.INVITEE_NOT_FOUND);
        }
        return found;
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

    /**
     * API-CTR-12. 볼 수 있는 초대인지 먼저 보고, 보낸 사람 정보를 받은 뒤에 열었다고 남긴다.
     * 먼저 남기면 user가 답하지 않을 때 받은 사람은 오류를 봤는데 초대는 연 것이 된다.
     */
    public InviteResponse getInvite(Long contractId, Long userId) {
        Long senderId = connectTransaction.findInviteSender(contractId, userId);
        PeerResponse creator = PeerResponse.forInvite(userClient.getSummary(senderId));
        ConnectTransaction.OpenedInvite opened = connectTransaction.openInvite(contractId, userId);
        return new InviteResponse(creator, opened.receiverRole(), opened.expiresAt());
    }

    /** API-CTR-10 */
    public CancelConnectResponse cancel(Long contractId, Long userId, CancelConnectRequest request) {
        return connectTransaction.cancel(contractId, userId, request.version());
    }

    /** API-CTR-13 */
    public ConnectedResponse acceptInvite(Long contractId, Long userId, String deviceId, String ipAddress) {
        requireDeviceId(deviceId);
        return connectTransaction.acceptInvite(contractId, userId, deviceId, ipAddress);
    }

    /** API-CTR-14 */
    public DeclineInviteResponse declineInvite(Long contractId, Long userId, String deviceId, String ipAddress) {
        requireDeviceId(deviceId);
        return connectTransaction.declineInvite(contractId, userId, deviceId, ipAddress);
    }

    /** X-Device-Id 헤더. 앱이 모든 요청에 싣고, DB 컬럼은 64자다 */
    private static void requireDeviceId(String deviceId) {
        if (deviceId == null || deviceId.isBlank() || deviceId.length() > 64) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
