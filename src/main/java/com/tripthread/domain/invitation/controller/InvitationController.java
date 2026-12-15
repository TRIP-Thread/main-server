package com.tripthread.domain.invitation.controller;

import com.tripthread.domain.invitation.dto.request.CreateInvitationRequest;
import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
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
public class InvitationController {

    private final InvitationService invitationService;

    @PostMapping
    public ResponseEntity<ApiResponse<InvitationItem>> sendInvitation(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody CreateInvitationRequest request
    ) {
        InvitationItem invitation = invitationService.sendInvitation(tripId, principal.userId(), request.inviteeUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(invitation));
    }
}
