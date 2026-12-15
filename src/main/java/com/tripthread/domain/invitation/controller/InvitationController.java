package com.tripthread.domain.invitation.controller;

import com.tripthread.domain.invitation.dto.request.CreateInvitationRequest;
import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}/invitations")
@Tag(name = "초대")
public class InvitationController {

    private final InvitationService invitationService;

    @PostMapping
    @Operation(
            summary = "여행방 초대 발송",
            description = "여행방의 활성 멤버가 다른 회원에게 대기 상태의 초대를 보냅니다. 멤버 등록은 초대 수락 시 진행됩니다."
    )
    public ResponseEntity<ApiResponse<InvitationItem>> sendInvitation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody CreateInvitationRequest request
    ) {
        InvitationItem invitation = invitationService.sendInvitation(tripId, principal.userId(), request.inviteeUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(invitation));
    }
}
