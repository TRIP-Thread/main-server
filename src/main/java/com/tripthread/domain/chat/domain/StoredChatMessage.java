package com.tripthread.domain.chat.domain;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class StoredChatMessage {
    private Long id;
    private Long tripId;
    private Long senderUserId;
    private String content;
}
