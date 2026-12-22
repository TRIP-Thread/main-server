package com.tripthread.domain.chat.dto.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ShareMessageRequestTest {
    @Test
    void acceptsOnlyMatchingSinglePositiveTarget() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new ShareMessageRequest("PLACE_SHARE", 12L, null))).isEmpty();
            assertThat(validator.validate(new ShareMessageRequest("POST_SHARE", null, 30L))).isEmpty();
            for (var request : List.of(
                    new ShareMessageRequest(null, 12L, null),
                    new ShareMessageRequest("TEXT", 12L, null),
                    new ShareMessageRequest("PLACE_SHARE", null, null),
                    new ShareMessageRequest("PLACE_SHARE", 12L, 30L),
                    new ShareMessageRequest("POST_SHARE", 12L, null),
                    new ShareMessageRequest("POST_SHARE", null, 0L),
                    new ShareMessageRequest("PLACE_SHARE", -1L, null))) {
                assertThat(validator.validate(request)).as("request=%s", request).isNotEmpty();
            }
        }
    }

    @Test
    void rejectsNumericCoercionAndKeepsSemanticValidationSeparate() {
        var json = JsonMapper.builder().build();
        assertThat(json.readValue("{\"type\":\"PLACE_SHARE\",\"placeId\":12}", ShareMessageRequest.class))
                .isEqualTo(new ShareMessageRequest("PLACE_SHARE", 12L, null));
        for (String id : List.of("\"12\"", "12.5", "true", "9223372036854775808")) {
            assertThatThrownBy(() -> json.readValue(
                    "{\"type\":\"PLACE_SHARE\",\"placeId\":" + id + "}", ShareMessageRequest.class))
                    .isInstanceOf(RuntimeException.class);
        }
        assertThat(json.readValue("{\"type\":\"UNKNOWN\"}", ShareMessageRequest.class).isTargetValid()).isFalse();
    }
}
