package com.tripthread.domain.plan.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record RemovePlanPlaceRequest(@NotNull @PositiveOrZero Long expectedVersion) {

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static RemovePlanPlaceRequest fromJson(@JsonProperty("expectedVersion") JsonNode expectedVersion) {
        return new RemovePlanPlaceRequest(PlanRequestJson.readInteger(expectedVersion, "expectedVersion"));
    }
}
