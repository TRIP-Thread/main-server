package com.tripthread.domain.chat.domain;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
public class StoredChatMessage {
    @Setter
    private Long id;
    private final Long tripId;
    private final Long senderUserId;
    private final String content;

    @Builder
    public StoredChatMessage(Long tripId, Long senderUserId, String content) {
        this.tripId = tripId;
        this.senderUserId = senderUserId;
        this.content = content;
    }
}
