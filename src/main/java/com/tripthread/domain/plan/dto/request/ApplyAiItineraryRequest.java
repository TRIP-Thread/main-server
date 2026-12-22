package com.tripthread.domain.plan.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record ApplyAiItineraryRequest(
        @NotNull @Positive Long aiItineraryId,
        @NotNull @PositiveOrZero Long expectedVersion
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static ApplyAiItineraryRequest fromJson(
            @JsonProperty("aiItineraryId") JsonNode aiItineraryId,
            @JsonProperty("expectedVersion") JsonNode expectedVersion
    ) {
        return new ApplyAiItineraryRequest(PlanRequestJson.readInteger(aiItineraryId, "aiItineraryId"),
                PlanRequestJson.readInteger(expectedVersion, "expectedVersion"));
    }
}