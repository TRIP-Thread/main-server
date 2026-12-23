package com.tripthread.domain.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.chat.domain.StoredChatMessage;
import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.event.ChatMessageCommitted;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ChatSharingServiceImplTest {
    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();
    @Mock private TripService trips;
    @Mock private ChatMapper messages;
    @Mock private ChatSharingMapper sharing;
    @Mock private PlaceService places;
    @Mock private FeedService feeds;
    @Mock private ChatMessageAssembler assembler;
    @Mock private ApplicationEventPublisher events;
    private ChatSharingServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ChatSharingServiceImpl(trips, messages, sharing, places, feeds, assembler,
                VALIDATORS.getValidator(), events);
    }

    @AfterAll
    static void closeValidation() {
        VALIDATORS.close();
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void mapsSemanticRequestViolationsToSharingErrorBeforeWriting(ShareMessageRequest request) {
        assertError(() -> service.share(37L, 7L, request), ErrorCode.CHAT_SHARE_TARGET_INVALID);
        verifyNoInteractions(messages, sharing, places, feeds, assembler, events);
    }

    static Stream<ShareMessageRequest> invalidRequests() {
        return Stream.of(
                null, new ShareMessageRequest("TEXT", 12L, null),
                new ShareMessageRequest("PLACE_SHARE", null, null),
                new ShareMessageRequest("PLACE_SHARE", 12L, 30L),
                new ShareMessageRequest("POST_SHARE", 12L, null),
                new ShareMessageRequest("PLACE_SHARE", 0L, null),
                new ShareMessageRequest("POST_SHARE", null, -1L));
    }

    @Test
    void rejectsMissingPlaceAndMissingOrDeletedPostWithoutWrites() {
        when(places.getPlaceSummaries(List.of(12L))).thenReturn(Map.of());
        assertError(() -> service.share(37L, 7L, new ShareMessageRequest("PLACE_SHARE", 12L, null)),
                ErrorCode.CHAT_SHARE_TARGET_INVALID);
        assertError(() -> service.share(37L, 7L, new ShareMessageRequest("POST_SHARE", null, 30L)),
                ErrorCode.CHAT_SHARE_TARGET_INVALID);
        when(feeds.getPostShareData(30L)).thenReturn(new PostShareData(30L, true, null, null, null, List.of()));
        assertError(() -> service.share(37L, 7L, new ShareMessageRequest("POST_SHARE", null, 30L)),
                ErrorCode.CHAT_SHARE_TARGET_INVALID);
        verifyNoInteractions(messages, sharing, events);
    }

    @Test
    void preservesFirstPlaceOccurrenceAndQueuesTheAssembledMessageAfterSavingReferences() {
        PlaceSummary first = place(12L);
        PlaceSummary second = place(18L);
        when(feeds.getPostShareData(30L))
                .thenReturn(new PostShareData(30L, false, "author", "preview", "image", List.of(second, first, second)));
        doAnswer(invocation -> {
            StoredChatMessage message = invocation.getArgument(0);
            message.setId(105L);
            assertThat(message.getTripId()).isEqualTo(37);
            assertThat(message.getSenderUserId()).isEqualTo(7);
            assertThat(message.getPostId()).isEqualTo(30);
            assertThat(message.getType()).isEqualTo("POST_SHARE");
            return null;
        }).when(messages).insertShare(any());
        var row = new ChatMessageRow(105L, 37L, 7L, "sender", null, "POST_SHARE", null, LocalDateTime.now(), 30L);
        ChatMessage assembled = ChatMessage.from(row);
        when(messages.selectById(105L)).thenReturn(row);
        when(assembler.assemble(37L, List.of(row))).thenReturn(List.of(assembled));

        assertThat(service.share(37L, 7L, new ShareMessageRequest("POST_SHARE", null, 30L))).isSameAs(assembled);
        var order = inOrder(trips, messages, sharing, assembler, events);
        order.verify(trips).requireActiveMemberForUpdate(37L, 7L);
        order.verify(messages).insertShare(any());
        order.verify(sharing).insertReferences(37L, 105L, List.of(18L, 12L));
        order.verify(messages).selectById(105L);
        order.verify(assembler).assemble(37L, List.of(row));
        order.verify(events).publishEvent(new ChatMessageCommitted(assembled));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void rejectsPostPlaceCountsOutsideTheCardContractWithoutWriting(int count) {
        List<PlaceSummary> sourcePlaces = java.util.stream.LongStream.rangeClosed(1, count)
                .mapToObj(this::place).toList();
        when(feeds.getPostShareData(30L))
                .thenReturn(new PostShareData(30L, false, "author", "preview", "image", sourcePlaces));
        assertError(() -> service.share(37L, 7L, new ShareMessageRequest("POST_SHARE", null, 30L)),
                ErrorCode.CHAT_SHARE_TARGET_INVALID);
        verifyNoInteractions(messages, sharing, assembler, events);
    }

    @Test
    void guardsMembershipBeforeDisclosingWhetherATargetExists() {
        when(trips.requireActiveMemberForUpdate(37L, 7L))
                .thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        assertError(() -> service.share(37L, 7L, new ShareMessageRequest("PLACE_SHARE", 12L, null)),
                ErrorCode.TRIP_FORBIDDEN);
        verifyNoInteractions(places, feeds, messages, sharing, events);
    }

    @Test
    void outOfRangePageDoesNotOverflowOrLoadPlaceCards() {
        when(sharing.countSharedPlaces(37L)).thenReturn(3L);
        var page = service.getSharedPlaces(37L, 7L, Integer.MAX_VALUE, 50);
        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.hasNext()).isFalse();
        verifyNoInteractions(assembler);
    }

    private PlaceSummary place(long id) {
        return new PlaceSummary(id, "place", PlaceCategory.CAFE, "https://example.test/p.jpg",
                BigDecimal.ONE, BigDecimal.TEN);
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
