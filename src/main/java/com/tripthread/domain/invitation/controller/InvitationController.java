package com.tripthread.domain.invitation.controller;

import com.tripthread.domain.invitation.dto.request.CreateInvitationRequest;
import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.dto.response.InvitationResponse;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
@Tag(name = "초대")
public class InvitationController {

    private final InvitationService invitationService;

    @PostMapping("/trips/{tripId}/invitations")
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

    @GetMapping("/invitations/received")
    @Operation(summary = "받은 초대 조회", description = "로그인한 회원이 받은 활성 여행방의 대기 초대를 조회합니다.")
    public ApiResponse<PageResponse<InvitationItem>> findReceivedInvitations(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ApiResponse.ok(invitationService.findReceivedInvitations(principal.userId(), page, size));
    }

    @GetMapping("/invitations/sent")
    @Operation(summary = "보낸 초대 조회", description = "로그인한 회원이 활성 여행방에서 보낸 초대와 응답 상태를 조회합니다.")
    public ApiResponse<PageResponse<InvitationItem>> findSentInvitations(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ApiResponse.ok(invitationService.findSentInvitations(principal.userId(), page, size));
    }

    @PostMapping("/invitations/{invitationId}/accept")
    @Operation(summary = "여행방 초대 수락", description = "초대받은 회원이 대기 중인 초대를 수락하고 여행방에 참여합니다.")
    public ApiResponse<InvitationResponse> acceptInvitation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long invitationId
    ) {
        return ApiResponse.ok(invitationService.acceptInvitation(invitationId, principal.userId()));
    }

    @PostMapping("/invitations/{invitationId}/reject")
    @Operation(summary = "여행방 초대 거절", description = "초대받은 회원이 대기 중인 초대를 거절합니다.")
    public ApiResponse<InvitationResponse> rejectInvitation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long invitationId
    ) {
        return ApiResponse.ok(invitationService.rejectInvitation(invitationId, principal.userId()));
    }
}
