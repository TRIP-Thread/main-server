package com.tripthread.domain.trip.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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
        return new CreateTripRequest(readText(title), readDate(startDate), readDate(endDate));
    }

    private static LocalDate readDate(JsonNode value) {
        String text = readText(value);
        if (text == null) {
            return null;
        }
        if (text.length() != 10) {
            throw new IllegalArgumentException("Trip dates must use YYYY-MM-DD format");
        }
        return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
    }

    private static String readText(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Trip fields must be strings");
        }
        return value.asString();
    }
}
