package com.tripthread.domain.plan.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record MovePlanPlaceRequest(
        Long dayNumber,
        @NotNull @PositiveOrZero Long expectedVersion
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static MovePlanPlaceRequest fromJson(
            @JsonProperty(value = "dayNumber", required = true) JsonNode dayNumber,
            @JsonProperty("expectedVersion") JsonNode expectedVersion
    ) {
        return new MovePlanPlaceRequest(
                PlanRequestJson.readInteger(dayNumber, "dayNumber"),
                PlanRequestJson.readInteger(expectedVersion, "expectedVersion")
        );
    }
}
