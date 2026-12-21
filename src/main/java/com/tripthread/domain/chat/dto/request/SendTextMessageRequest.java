package com.tripthread.domain.chat.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

public record SendTextMessageRequest(String content) {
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
