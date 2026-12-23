package com.tripthread.domain.chat.service;

import com.tripthread.domain.chat.domain.StoredChatMessage;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.ReadMessagesResponse;
import com.tripthread.domain.chat.event.ChatMessageCommitted;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.CursorResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {
    private final TripService tripService;
    private final TripChatService membershipService;
    private final ChatMapper mapper;
    private final ApplicationEventPublisher events;
    private final ChatMessageAssembler assembler;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CursorResponse<ChatMessage> getMessages(Long tripId, Long userId, Long beforeMessageId, int size) {
        if (size < 1 || size > 50 || (beforeMessageId != null && beforeMessageId < 1)) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        TripChatMembership member = membershipService.getMembership(tripId, userId);
        List<ChatMessageRow> rows = mapper.selectHistory(tripId, member.joinedAfterMessageId(), beforeMessageId, size + 1);
        boolean hasNext = rows.size() > size;
        List<ChatMessageRow> pageRows = rows.stream().limit(size).toList();
        List<ChatMessage> items = new ArrayList<>(assembler.assemble(tripId, pageRows));
        Collections.reverse(items);
        Long cursor = hasNext ? items.getFirst().messageId() : null;
        return CursorResponse.of(items, cursor, hasNext);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReadMessagesResponse markRead(Long tripId, Long userId) {
        TripChatMembership started = membershipService.getMembership(tripId, userId);
        tripService.requireActiveMemberForUpdate(tripId, userId);
        TripChatMembership current = membershipService.getMembership(tripId, userId);
        if (!started.sameParticipation(current)) {
            return new ReadMessagesResponse(tripId, current.lastReadMessageId());
        }
        Long latest = mapper.selectLatestVisibleId(tripId, current.joinedAfterMessageId());
        TripChatMembership updated = membershipService.advanceRead(tripId, started, latest);
        return new ReadMessagesResponse(tripId, updated.lastReadMessageId());
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatMessage sendText(Long tripId, Long userId, TripChatMembership participation, String content) {
        tripService.requireActiveMemberForUpdate(tripId, userId);
        TripChatMembership current = membershipService.getMembership(tripId, userId);
        if (!participation.sameParticipation(current)) {
            throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
        }
        if (content == null || content.isBlank()) {
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_EMPTY);
        }
        if (content.codePointCount(0, content.length()) > 1000) {
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_TOO_LONG);
        }
        StoredChatMessage stored = StoredChatMessage.builder()
                .tripId(tripId)
                .senderUserId(userId)
                .content(content)
                .build();
        mapper.insertText(stored);
        ChatMessage message = ChatMessage.from(mapper.selectById(stored.getId()));
        events.publishEvent(new ChatMessageCommitted(message));
        return message;
    }
}
