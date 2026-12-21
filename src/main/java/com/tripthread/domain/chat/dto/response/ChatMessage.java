package com.tripthread.domain.chat.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.user.dto.response.UserSummary;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record ChatMessage(
        Long messageId, Long tripId, UserSummary sender, String type, String content,
        SharedPost post, List<ChatPlace> places,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSXXX") OffsetDateTime createdAt
) {
    public static ChatMessage from(ChatMessageRow row) {
        return new ChatMessage(row.messageId(), row.tripId(),
                new UserSummary(row.senderUserId(), row.nickname(), row.profileImageUrl()),
                row.type(), row.content(), null, List.of(),
                row.createdAt().atZone(ZoneId.of("Asia/Seoul")).toOffsetDateTime());
    }

    public record SharedPost(Long postId, boolean deleted, String authorNickname,
                             String contentPreview, String thumbnailUrl) {
    }

    public record ChatPlace(Long placeId, String name, String category, String thumbnailUrl,
                            BigDecimal latitude, BigDecimal longitude,
                            Registration registration) {
    }

    public record Registration(String status, Integer dayNumber) {
    }
}
