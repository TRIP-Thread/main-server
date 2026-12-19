package com.tripthread.domain.trip.dto.request;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import tools.jackson.databind.JsonNode;

final class TripRequestJson {

    private TripRequestJson() {
    }

    static LocalDate readDate(JsonNode value) {
        String text = readText(value);
        if (text == null) {
            return null;
        }
        if (text.length() != 10) {
            throw new IllegalArgumentException("Trip dates must use YYYY-MM-DD format");
        }
        return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
    }

    static String readText(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Trip fields must be strings");
        }
        return value.asString();
    }
}
