package com.tripthread.domain.ai.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record GenerateAiItineraryRequest(@CodePointLength(max = 500) String userPrompt) {

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static GenerateAiItineraryRequest fromJson(@JsonProperty("userPrompt") JsonNode value) {
        return new GenerateAiItineraryRequest(prompt(value));
    }

    static String prompt(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("userPrompt must be a string");
        }
        return value.asString();
    }
}
