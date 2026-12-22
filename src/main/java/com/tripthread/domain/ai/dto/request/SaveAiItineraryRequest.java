package com.tripthread.domain.ai.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record SaveAiItineraryRequest(@CodePointLength(max = 100) String title) {
    public SaveAiItineraryRequest {
        title = title == null || title.isBlank() ? null : title.strip();
    }

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static SaveAiItineraryRequest fromJson(@JsonProperty("title") JsonNode title) {
        if (title == null || title.isNull()) {
            return new SaveAiItineraryRequest(null);
        }
        if (!title.isTextual()) {
            throw new IllegalArgumentException("Title must be a string");
        }
        return new SaveAiItineraryRequest(title.asString());
    }
}
