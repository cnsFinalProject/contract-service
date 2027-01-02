package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.ChangeAcceptResponse;
import com.br.contract.dto.ChangeAnswerResponse;
import com.br.contract.dto.ChangeBatchCancelResponse;
import com.br.contract.dto.ChangeBatchDetailResponse;
import com.br.contract.dto.ChangeBatchRequest;
import com.br.contract.dto.ChangeBatchResponse;
import com.br.contract.dto.ChangeListResponse;
import com.br.contract.dto.ChangeProposeRequest;
import com.br.contract.dto.ChangeProposeResponse;
import com.br.contract.dto.ChangeRejectRequest;
import com.br.contract.service.ChangeService;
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

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "약속 변경", description = "체결한 약속의 갚는 날 바꾸기 요청")
public class ChangeController {

    private final ChangeService changeService;

    @PostMapping("/contracts/{contractId}/changes")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "API-CTR-29 변경 요청 보내기")
    public ChangeProposeResponse propose(@CurrentUser AuthUser user, @PathVariable Long contractId,
            @Valid @RequestBody ChangeProposeRequest request) {
        return changeService.propose(user.userId(), contractId, request);
    }

    @GetMapping("/contracts/{contractId}/changes")
    @Operation(summary = "API-CTR-33 변경 요청 목록")
    public ChangeListResponse getChanges(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return changeService.getChanges(user.userId(), contractId);
    }

    @PostMapping("/changes/{changeId}/withdraw")
    @Operation(summary = "API-CTR-30 변경 요청 거두기")
    public ChangeAnswerResponse withdraw(@CurrentUser AuthUser user, @PathVariable Long changeId) {
        return changeService.withdraw(user.userId(), changeId);
    }

    @PostMapping("/changes/{changeId}/accept")
    @Operation(summary = "API-CTR-31 변경 요청 수락")
    public ChangeAcceptResponse accept(@CurrentUser AuthUser user, @PathVariable Long changeId) {
        return changeService.accept(user.userId(), changeId);
    }

    @PostMapping("/changes/{changeId}/accept-cancel")
    @Operation(summary = "API-CTR-36 함께 받은 변경 요청의 수락 취소")
    public ChangeAnswerResponse cancelAccept(@CurrentUser AuthUser user, @PathVariable Long changeId) {
        return changeService.cancelAccept(user.userId(), changeId);
    }

    @PostMapping("/changes/{changeId}/reject")
    @Operation(summary = "API-CTR-32 변경 요청 거절")
    public ChangeAnswerResponse reject(@CurrentUser AuthUser user, @PathVariable Long changeId,
            @Valid @RequestBody ChangeRejectRequest request) {
        return changeService.reject(user.userId(), changeId, request);
    }

    @PostMapping("/change-batches")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "API-CTR-34 여러 약속에 한 번에 변경 요청 보내기")
    public ChangeBatchResponse proposeBatch(@CurrentUser AuthUser user,
            @Valid @RequestBody ChangeBatchRequest request) {
        return changeService.proposeBatch(user.userId(), request);
    }

    @PostMapping("/change-batches/{batchId}/cancel")
    @Operation(summary = "API-CTR-35 함께 보낸 변경 요청 모두 거두기")
    public ChangeBatchCancelResponse cancelBatch(@CurrentUser AuthUser user, @PathVariable Long batchId) {
        return changeService.cancelBatch(user.userId(), batchId);
    }

    @GetMapping("/change-batches/{batchId}")
    @Operation(summary = "API-CTR-37 함께 보낸 변경 요청 보기")
    public ChangeBatchDetailResponse getBatch(@CurrentUser AuthUser user, @PathVariable Long batchId) {
        return changeService.getBatch(user.userId(), batchId);
    }
}
