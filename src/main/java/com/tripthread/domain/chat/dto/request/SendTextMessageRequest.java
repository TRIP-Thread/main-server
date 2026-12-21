package com.tripthread.domain.chat.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record SendTextMessageRequest(@NotBlank @CodePointLength(max = 1000) String content) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static SendTextMessageRequest fromJson(@JsonProperty("content") JsonNode content) {
        if (content == null || content.isNull()) {
            return new SendTextMessageRequest(null);
        }
        if (!content.isString()) {
            throw new IllegalArgumentException("content must be a string");
        }
        return new SendTextMessageRequest(content.stringValue());
    }
}
