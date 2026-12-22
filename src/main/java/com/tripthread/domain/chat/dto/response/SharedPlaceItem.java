package com.tripthread.domain.chat.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripthread.domain.chat.dto.response.ChatMessage.ChatPlace;
import com.tripthread.domain.chat.dto.response.ChatMessage.Registration;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

public record SharedPlaceItem(
        Long placeId, String name, String category, String thumbnailUrl,
        BigDecimal latitude, BigDecimal longitude, Registration registration,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime lastSharedAt
) {
    public static SharedPlaceItem from(ChatPlace place, LocalDateTime lastSharedAt) {
        return new SharedPlaceItem(place.placeId(), place.name(), place.category(), place.thumbnailUrl(),
                place.latitude(), place.longitude(), place.registration(),
                lastSharedAt.atZone(ZoneId.of("Asia/Seoul")).toOffsetDateTime());
    }
}
