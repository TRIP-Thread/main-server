package com.tripthread.domain.trip.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import tools.jackson.databind.JsonNode;

public record UpdateTripPeriodRequest(
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @PositiveOrZero Long expectedVersion
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static UpdateTripPeriodRequest fromJson(
            @JsonProperty("startDate") JsonNode startDate,
            @JsonProperty("endDate") JsonNode endDate,
            @JsonProperty("expectedVersion") JsonNode expectedVersion
    ) {
        return new UpdateTripPeriodRequest(
                TripRequestJson.readDate(startDate), TripRequestJson.readDate(endDate), readVersion(expectedVersion)
        );
    }

    private static Long readVersion(JsonNode version) {
        if (version == null || version.isNull()) {
            return null;
        }
        if (!version.isIntegralNumber() || !version.canConvertToLong()) {
            throw new IllegalArgumentException("expectedVersion must be an integer in the long range");
        }
        return version.longValue();
    }
}
