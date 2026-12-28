package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.AnswerRequest;
import com.br.contract.dto.CancelConnectRequest;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.ConnectedResponse;
import com.br.contract.dto.DeclineInviteResponse;
import com.br.contract.dto.InviteResponse;
import com.br.contract.dto.InviteeResponse;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.PeerConfirmResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.RejectConnectResponse;
import com.br.contract.dto.ScanResponse;
import com.br.contract.service.ConnectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "connect", description = "상대 연결")
public class ConnectController {

    /** gateway가 확인한 앱의 IP. 앱이 보낸 같은 이름의 헤더는 gateway가 지운다 */
    private static final String CLIENT_IP = "X-Client-Ip";

    private final ConnectService connectService;

    @Operation(summary = "API-CTR-04 / F-CTR-03, F-CTR-04, F-CTR-05, F-CTR-07 계약 생성")
    @PostMapping("/join")
    @ResponseStatus(HttpStatus.CREATED)
    public JoinResponse join(@CurrentUser AuthUser user, @Valid @RequestBody JoinRequest request) {
        return connectService.join(user.userId(), request);
    }

    @Operation(summary = "API-CTR-05 / F-CTR-05 QR 갱신")
    @PostMapping("/contracts/{contractId}/qr")
    public QrTokenResponse refreshQr(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return connectService.refreshQr(contractId, user.userId());
    }

    @Operation(summary = "API-CTR-06 / F-CTR-05, F-CTR-06 QR 스캔")
    @PostMapping("/join/{token}")
    public ScanResponse scan(@CurrentUser AuthUser user, @PathVariable String token) {
        return connectService.scan(token, user.userId());
    }

    @Operation(summary = "API-CTR-07 / F-CTR-06 상대 확인")
    @PostMapping("/contracts/{contractId}/confirm")
    public PeerConfirmResponse confirm(
            @CurrentUser AuthUser user, @PathVariable Long contractId, @Valid @RequestBody AnswerRequest request) {
        return connectService.confirm(contractId, user.userId(), user.deviceId());
    }

    @Operation(summary = "API-CTR-08 / F-CTR-06 연결 승인")
    @PostMapping("/contracts/{contractId}/approve")
    public ConnectedResponse approve(
            @CurrentUser AuthUser user, @PathVariable Long contractId, @Valid @RequestBody AnswerRequest request) {
        return connectService.approve(contractId, user.userId(), user.deviceId());
    }

    @Operation(summary = "API-CTR-09 / F-CTR-06, F-CTR-09 연결 거절")
    @PostMapping("/contracts/{contractId}/reject")
    public RejectConnectResponse reject(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return connectService.reject(contractId, user.userId(), user.deviceId());
    }

    @Operation(summary = "API-CTR-11 / F-CTR-07 초대 대상 조회")
    @GetMapping("/join/invitee")
    public InviteeResponse findInvitee(@CurrentUser AuthUser user, @RequestParam String loginId) {
        return connectService.findInvitee(user.userId(), loginId);
    }

    @Operation(summary = "API-CTR-12 / F-CTR-08 초대 조회")
    @GetMapping("/contracts/{contractId}/invite")
    public InviteResponse getInvite(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return connectService.getInvite(contractId, user.userId());
    }

    @Operation(summary = "API-CTR-13 / F-CTR-08, F-CTR-06 초대 수락")
    @PostMapping("/contracts/{contractId}/invite/accept")
    public ConnectedResponse acceptInvite(
            @CurrentUser AuthUser user, @PathVariable Long contractId,
            @Parameter(hidden = true) @RequestHeader(name = CLIENT_IP, required = false) String ipAddress) {
        return connectService.acceptInvite(contractId, user.userId(), user.deviceId(), ipAddress);
    }

    @Operation(summary = "API-CTR-14 / F-CTR-07, F-CTR-08 초대 거절")
    @PostMapping("/contracts/{contractId}/invite/decline")
    public DeclineInviteResponse declineInvite(
            @CurrentUser AuthUser user, @PathVariable Long contractId,
            @Parameter(hidden = true) @RequestHeader(name = CLIENT_IP, required = false) String ipAddress) {
        return connectService.declineInvite(contractId, user.userId(), user.deviceId(), ipAddress);
    }

    @Operation(summary = "API-CTR-10 / F-CTR-06, F-CTR-07 연결 취소")
    @PostMapping("/contracts/{contractId}/cancel")
    public CancelConnectResponse cancel(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                        @Valid @RequestBody CancelConnectRequest request) {
        return connectService.cancel(contractId, user.userId(), request);
    }
}
