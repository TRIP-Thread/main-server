package com.tripthread.domain.plan.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record AddPlanPlaceRequest(
        @NotNull @Positive Long placeId,
        Long dayNumber,
        @NotNull @PositiveOrZero Long expectedVersion
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static AddPlanPlaceRequest fromJson(
            @JsonProperty("placeId") JsonNode placeId,
            @JsonProperty(value = "dayNumber", required = true) JsonNode dayNumber,
            @JsonProperty("expectedVersion") JsonNode expectedVersion
    ) {
        return new AddPlanPlaceRequest(
                PlanRequestJson.readInteger(placeId, "placeId"), PlanRequestJson.readInteger(dayNumber, "dayNumber"),
                PlanRequestJson.readInteger(expectedVersion, "expectedVersion")
        );
    }
}
