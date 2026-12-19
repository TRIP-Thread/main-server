package com.tripthread.domain.trip.dto.request;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import tools.jackson.databind.JsonNode;

final class TripRequestJson {

    private static final LocalDate YEAR_ZERO_LEAP_DAY = LocalDate.of(0, 2, 29);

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
        LocalDate date = LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
        if (YEAR_ZERO_LEAP_DAY.equals(date)) {
            throw new IllegalArgumentException("MySQL DATE does not support February 29 in year 0000");
        }
        return date;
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
