package com.tripthread.domain.feed.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record UpdatePostRequest(
        @NotBlank @CodePointLength(max = 1000) String content
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static UpdatePostRequest fromJson(@JsonProperty("content") JsonNode content) {
        return new UpdatePostRequest(readContent(content));
    }

    static String readContent(JsonNode content) {
        if (content == null || content.isNull()) {
            return null;
        }
        if (!content.isString()) {
            throw new IllegalArgumentException("content must be a string");
        }
        return content.stringValue();
    }
}
