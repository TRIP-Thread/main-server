package com.tripthread.domain.chat.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.JsonNode;

public record ShareMessageRequest(
        @NotBlank @Pattern(regexp = "PLACE_SHARE|POST_SHARE") String type,
        @Positive Long placeId,
        @Positive Long postId
) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static ShareMessageRequest fromJson(
            @JsonProperty("type") JsonNode type,
            @JsonProperty("placeId") JsonNode placeId,
            @JsonProperty("postId") JsonNode postId
    ) {
        if (type != null && !type.isNull() && !type.isString()) {
            throw new IllegalArgumentException("type must be a string");
        }
        return new ShareMessageRequest(type == null || type.isNull() ? null : type.stringValue(),
                readId(placeId), readId(postId));
    }

    @AssertTrue
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isTargetValid() {
        return "PLACE_SHARE".equals(type) ? placeId != null && postId == null
                : "POST_SHARE".equals(type) && postId != null && placeId == null;
    }

    private static Long readId(JsonNode id) {
        if (id == null || id.isNull()) {
            return null;
        }
        if (!id.isIntegralNumber() || !id.canConvertToLong()) {
            throw new IllegalArgumentException("share target must be an integer ID");
        }
        return id.longValue();
    }
}
