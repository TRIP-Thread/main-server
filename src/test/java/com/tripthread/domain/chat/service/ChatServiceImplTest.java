package com.tripthread.domain.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.event.ChatMessageCommitted;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.service.TripChatService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ChatServiceImplTest {
    private final LocalDateTime joined = LocalDateTime.of(2026, 12, 21, 12, 0);
    private final TripChatMembership member = new TripChatMembership(7L, joined, 10L, null);
    @Mock private TripService trips;
    @Mock private TripChatService memberships;
    @Mock private ChatMapper mapper;
    @Mock private ApplicationEventPublisher events;
    @Mock private ChatMessageAssembler assembler;
    @InjectMocks private ChatServiceImpl service;

    @Test
    void returnsNewestPageInAscendingOrderAndOnlyReturnsCursorWhenThereIsAnotherPage() {
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
        when(mapper.selectHistory(33L, 10L, null, 3)).thenReturn(List.of(row(15L), row(14L), row(13L)));
        when(assembler.assemble(33L, List.of(row(15L), row(14L))))
                .thenReturn(List.of(ChatMessage.from(row(15L)), ChatMessage.from(row(14L))));
        var page = service.getMessages(33L, 7L, null, 2);
        verify(assembler).assemble(33L, List.of(row(15L), row(14L)));
        assertThat(page.items()).extracting(message -> message.messageId()).containsExactly(14L, 15L);
        assertThat(page.nextCursor()).isEqualTo(14L);
        assertThat(page.hasNext()).isTrue();
        when(mapper.selectHistory(33L, 10L, 14L, 3)).thenReturn(List.of(row(13L)));
        when(assembler.assemble(33L, List.of(row(13L)))).thenReturn(List.of(ChatMessage.from(row(13L))));
        var last = service.getMessages(33L, 7L, 14L, 2);
        assertThat(last.nextCursor()).isNull();
        assertThat(last.hasNext()).isFalse();
    }

    @Test
    void validatesPaginationAndPreservesBoundaryForOldCursor() {
        assertError(() -> service.getMessages(33L, 7L, null, 51), ErrorCode.COMMON_INVALID_INPUT);
        assertError(() -> service.getMessages(33L, 7L, 0L, 30), ErrorCode.COMMON_INVALID_INPUT);
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
        when(mapper.selectHistory(33L, 10L, 5L, 31)).thenReturn(List.of());
        var empty = service.getMessages(33L, 7L, 5L, 30);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.nextCursor()).isNull();
        assertThat(empty.hasNext()).isFalse();
    }

    @Test
    void staleReadRequestCannotAdvanceTheNewParticipation() {
        var rejoined = new TripChatMembership(7L, joined.plusSeconds(1), 20L, null);
        when(memberships.getMembership(33L, 7L)).thenReturn(member, rejoined);
        assertThat(service.markRead(33L, 7L).lastReadMessageId()).isNull();
        verify(trips).requireActiveMemberForUpdate(33L, 7L);
        verifyNoInteractions(mapper);
        verify(memberships, never()).advanceRead(any(), any(), any());
    }

    @Test
    void advancesOnlyWithinCurrentBoundary() {
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
        when(mapper.selectLatestVisibleId(33L, 10L)).thenReturn(15L);
        when(memberships.advanceRead(33L, member, 15L))
                .thenReturn(new TripChatMembership(7L, joined, 10L, 15L));
        assertThat(service.markRead(33L, 7L).lastReadMessageId()).isEqualTo(15);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void rejectsBlankText(String content) {
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
        assertError(() -> service.sendText(33L, 7L, member, content), ErrorCode.CHAT_MESSAGE_EMPTY);
        verifyNoInteractions(mapper, events);
    }

    @Test
    void rejectsMoreThan1000UnicodeCodePoints() {
        when(memberships.getMembership(33L, 7L)).thenReturn(member);
        assertError(() -> service.sendText(33L, 7L, member, "가".repeat(1001)), ErrorCode.CHAT_MESSAGE_TOO_LONG);
        verify(events, never()).publishEvent(any(ChatMessageCommitted.class));
    }

    @Test
    void rejectsAnOldConnectionAfterRejoinBeforeSavingText() {
        when(memberships.getMembership(33L, 7L))
                .thenReturn(new TripChatMembership(7L, joined.plusSeconds(1), 20L, null));
        assertError(() -> service.sendText(33L, 7L, member, "text"), ErrorCode.TRIP_FORBIDDEN);
        verifyNoInteractions(mapper, events);
    }

    private ChatMessageRow row(long id) {
        return new ChatMessageRow(id, 33L, 7L, "tester", null, "TEXT", "content", joined, null);
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
