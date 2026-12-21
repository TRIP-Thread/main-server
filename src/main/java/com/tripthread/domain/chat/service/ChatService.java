package com.tripthread.domain.chat.service;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.ReadMessagesResponse;
import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.global.response.CursorResponse;

public interface ChatService {
    CursorResponse<ChatMessage> getMessages(Long tripId, Long userId, Long beforeMessageId, int size);

    ReadMessagesResponse markRead(Long tripId, Long userId);

    ChatMessage sendText(Long tripId, Long userId, TripChatMembership participation, String content);
}
