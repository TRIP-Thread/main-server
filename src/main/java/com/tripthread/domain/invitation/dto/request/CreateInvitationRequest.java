package com.tripthread.domain.invitation.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.JsonNode;

public record CreateInvitationRequest(@NotNull @Positive Long inviteeUserId) {

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static CreateInvitationRequest fromJson(@JsonProperty("inviteeUserId") JsonNode inviteeUserId) {
        if (inviteeUserId == null || inviteeUserId.isNull()) {
            return new CreateInvitationRequest(null);
        }
        if (!inviteeUserId.isIntegralNumber() || !inviteeUserId.canConvertToLong()) {
            throw new IllegalArgumentException("inviteeUserId must be an integer");
        }
        return new CreateInvitationRequest(inviteeUserId.longValue());
    }
}
