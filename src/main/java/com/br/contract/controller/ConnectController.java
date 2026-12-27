package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.CancelConnectRequest;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.InviteResponse;
import com.br.contract.dto.JoinRequest;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.ScanResponse;
import com.br.contract.service.ConnectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * TODO(3.3.2.1): 확인, 승인, 거절(API-CTR-07~09)은 기기 번호 컬럼(V9)이 들어오면 더한다
 * TODO(3.3.2.2): 초대 대상 조회(API-CTR-11)는 common 로그 수정 뒤, 수락과 거절(API-CTR-13, 14)은 DB 변경 뒤에 더한다
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "connect", description = "상대 연결")
public class ConnectController {

    private final ConnectService connectService;

    @Operation(summary = "API-CTR-04 / F-CTR-03, F-CTR-04, F-CTR-05 계약 생성")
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

    @Operation(summary = "API-CTR-12 / F-CTR-08 초대 조회")
    @GetMapping("/contracts/{contractId}/invite")
    public InviteResponse getInvite(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return connectService.getInvite(contractId, user.userId());
    }

    @Operation(summary = "API-CTR-10 / F-CTR-06, F-CTR-07 연결 취소")
    @PostMapping("/contracts/{contractId}/cancel")
    public CancelConnectResponse cancel(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                        @Valid @RequestBody CancelConnectRequest request) {
        return connectService.cancel(contractId, user.userId(), request);
    }
}
