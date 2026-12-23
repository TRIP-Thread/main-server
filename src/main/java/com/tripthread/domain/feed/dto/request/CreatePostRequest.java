package com.tripthread.domain.feed.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tripthread.domain.feed.enums.PostPlaceMode;
import jakarta.validation.constraints.NotBlank;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record CreatePostRequest(
        @NotBlank @CodePointLength(max = 1000) String content,
        PostPlaceMode placeMode,
        List<Long> placeIds,
        PostCourseRequest course
) {
    public CreatePostRequest(String content, PostPlaceMode placeMode, List<Long> placeIds) {
        this(content, placeMode, placeIds, null);
    }

    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static CreatePostRequest fromJson(
            @JsonProperty("content") JsonNode content,
            @JsonProperty("placeMode") JsonNode mode,
            @JsonProperty("placeIds") JsonNode ids,
            @JsonProperty("course") JsonNode course
    ) {
        PostPlaceMode placeMode = switch (mode != null && mode.isString() ? mode.stringValue() : null) {
            case "SINGLE" -> PostPlaceMode.SINGLE;
            case "MULTI" -> PostPlaceMode.MULTI;
            case null, default -> null;
        };
        return new CreatePostRequest(UpdatePostRequest.readContent(content), placeMode,
                readPlaceIds(ids), PostCourseRequest.read(course));
    }

    static List<Long> readPlaceIds(JsonNode ids) {
        List<Long> placeIds = new ArrayList<>();
        if (ids != null && ids.isArray()) {
            for (JsonNode id : ids) {
                placeIds.add(id.isIntegralNumber() && id.canConvertToLong() ? id.longValue() : null);
            }
        }
        return placeIds;
    }
}
