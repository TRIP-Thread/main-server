package com.tripthread.domain.chat.event;

import com.tripthread.domain.chat.dto.response.ChatMessage;

public record ChatMessageCommitted(ChatMessage message) {
}
