package com.tripthread.domain.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.chat.mapper.SharedPlaceReference;
import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.response.PlanPlaceRegistration;
import com.tripthread.domain.plan.service.PlanRegistrationService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatMessageAssemblerTest {
    @Mock private ChatSharingMapper sharing;
    @Mock private PlaceService places;
    @Mock private FeedService feeds;
    @Mock private PlanRegistrationService plans;
    @InjectMocks private ChatMessageAssembler assembler;

    @Test
    void textAndEmptyPagesNeedNoSharingQueries() {
        var text = new ChatMessageRow(105L, 37L, 7L, "sender", null, "TEXT", "hello",
                LocalDateTime.of(2026, 12, 22, 10, 0), null);
        assertThat(assembler.assemble(37L, List.of(text))).containsExactly(ChatMessage.from(text));
        assertThat(assembler.assemble(37L, List.of())).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(sharing, places, feeds, plans);
    }

    @Test
    void deletedOriginalCannotRemoveStoredPlaceReferencesOrCurrentRegistration() {
        when(sharing.selectReferences(37L, List.of(105L, 106L))).thenReturn(List.of(
                new SharedPlaceReference(105L, 18L), new SharedPlaceReference(105L, 12L),
                new SharedPlaceReference(106L, 12L)));
        when(places.getPlaceSummaries(anyList())).thenReturn(Map.of(12L, place(12), 18L, place(18)));
        when(plans.getRegistrations(org.mockito.ArgumentMatchers.eq(37L), anyList()))
                .thenReturn(Map.of(12L, new PlanPlaceRegistration(12L, 2), 18L, new PlanPlaceRegistration(18L, null)));
        when(feeds.getPostShareDataByIds(List.of(30L)))
                .thenReturn(Map.of(30L, new PostShareData(30L, true, null, null, null, List.of())));
        var rows = List.of(row(104, "TEXT", null), row(105, "POST_SHARE", 30L), row(106, "POST_SHARE", 30L));

        var result = assembler.assemble(37L, rows);
        assertThat(result.getFirst().places()).isEmpty();
        var shared = result.get(1);
        assertThat(shared.post().postId()).isEqualTo(30);
        assertThat(shared.post().deleted()).isTrue();
        assertThat(shared.post().authorNickname()).isNull();
        assertThat(shared.post().contentPreview()).isNull();
        assertThat(shared.post().thumbnailUrl()).isNull();
        assertThat(shared.places()).extracting(card -> card.placeId()).containsExactly(18L, 12L);
        assertThat(shared.places().getFirst().registration().status()).isEqualTo("CANDIDATE");
        assertThat(shared.places().getLast().registration().dayNumber()).isEqualTo(2);
        verify(feeds).getPostShareDataByIds(List.of(30L));
        verify(places).getPlaceSummaries(anyList());
    }

    @Test
    void missingOriginalIsUnavailableButItsStoredPlaceCardSurvives() {
        when(sharing.selectReferences(37L, List.of(105L)))
                .thenReturn(List.of(new SharedPlaceReference(105L, 12L)));
        when(places.getPlaceSummaries(List.of(12L))).thenReturn(Map.of(12L, place(12)));
        when(plans.getRegistrations(37L, List.of(12L))).thenReturn(Map.of());
        when(feeds.getPostShareDataByIds(List.of(30L))).thenReturn(Map.of());
        var message = assembler.assemble(37L, List.of(row(105, "POST_SHARE", 30L))).getFirst();
        assertThat(message.post().deleted()).isTrue();
        assertThat(message.places().getFirst().registration().status()).isEqualTo("UNREGISTERED");
    }

    @Test
    void directPlaceShareDoesNotNeedFeedLookup() {
        when(sharing.selectReferences(37L, List.of(105L)))
                .thenReturn(List.of(new SharedPlaceReference(105L, 12L)));
        when(places.getPlaceSummaries(List.of(12L))).thenReturn(Map.of(12L, place(12)));
        when(plans.getRegistrations(37L, List.of(12L))).thenReturn(Map.of());
        var message = assembler.assemble(37L, List.of(row(105, "PLACE_SHARE", null))).getFirst();
        assertThat(message.post()).isNull();
        assertThat(message.places()).hasSize(1);
        org.mockito.Mockito.verifyNoInteractions(feeds);
    }

    private ChatMessageRow row(long id, String type, Long postId) {
        return new ChatMessageRow(id, 37L, 7L, "sender", null, type,
                "TEXT".equals(type) ? "text" : null, LocalDateTime.of(2026, 12, 22, 10, 0), postId);
    }

    private PlaceSummary place(long id) {
        return new PlaceSummary(id, "place", PlaceCategory.CAFE, "https://example.test/p.jpg",
                BigDecimal.ONE, BigDecimal.TEN);
    }
}
