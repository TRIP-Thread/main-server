package com.tripthread.domain.chat.mapper;

import java.time.LocalDateTime;

public record ChatMessageRow(
        Long messageId, Long tripId, Long senderUserId, String nickname, String profileImageUrl,
        String type, String content, LocalDateTime createdAt, Long postId
) {
}
