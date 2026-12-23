package com.tripthread.domain.trip.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record CreateTripRequest(
        @NotBlank @CodePointLength(max = 100) String title,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate
) {
    public CreateTripRequest {
        if (title != null) {
            title = title.strip();
        }
    }

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static CreateTripRequest fromJson(
            @JsonProperty("title") JsonNode title,
            @JsonProperty("startDate") JsonNode startDate,
            @JsonProperty("endDate") JsonNode endDate
    ) {
        return new CreateTripRequest(
                TripRequestJson.readText(title), TripRequestJson.readDate(startDate), TripRequestJson.readDate(endDate)
        );
    }
}
