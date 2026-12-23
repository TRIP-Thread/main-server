package com.tripthread.domain.plan.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record ReorderPlanDayRequest(
        @NotNull List<@NotNull @Positive Long> placeIds,
        @NotNull @PositiveOrZero Long expectedVersion
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static ReorderPlanDayRequest fromJson(
            @JsonProperty("placeIds") JsonNode placeIds,
            @JsonProperty("expectedVersion") JsonNode expectedVersion
    ) {
        List<Long> ids = null;
        if (placeIds != null && !placeIds.isNull()) {
            if (!placeIds.isArray()) {
                throw new IllegalArgumentException("placeIds must be an array of integer IDs");
            }
            ids = new ArrayList<>();
            for (JsonNode id : placeIds) {
                ids.add(PlanRequestJson.readInteger(id, "placeIds"));
            }
        }
        return new ReorderPlanDayRequest(ids, PlanRequestJson.readInteger(expectedVersion, "expectedVersion"));
    }
}
