package com.tripthread.domain.ai.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record RegenerateAiItineraryRequest(
        @NotBlank @CodePointLength(max = 500) String userPrompt
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static RegenerateAiItineraryRequest fromJson(@JsonProperty("userPrompt") JsonNode value) {
        return new RegenerateAiItineraryRequest(GenerateAiItineraryRequest.prompt(value));
    }
}
