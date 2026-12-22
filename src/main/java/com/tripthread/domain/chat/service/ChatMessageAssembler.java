package com.tripthread.domain.chat.service;

import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.ChatMessage.ChatPlace;
import com.tripthread.domain.chat.dto.response.ChatMessage.Registration;
import com.tripthread.domain.chat.dto.response.ChatMessage.SharedPost;
import com.tripthread.domain.chat.mapper.ChatMessageRow;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.chat.mapper.SharedPlaceReference;
import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.response.PlanPlaceRegistration;
import com.tripthread.domain.plan.service.PlanRegistrationService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatMessageAssembler {
    private final ChatSharingMapper sharing;
    private final PlaceService places;
    private final FeedService feeds;
    private final PlanRegistrationService plans;

    public List<ChatMessage> assemble(Long tripId, List<ChatMessageRow> rows) {
        List<Long> sharedIds = rows.stream().filter(row -> !"TEXT".equals(row.type()))
                .map(ChatMessageRow::messageId).toList();
        if (sharedIds.isEmpty()) {
            return rows.stream().map(ChatMessage::from).toList();
        }
        Map<Long, List<Long>> references = sharing.selectReferences(tripId, sharedIds).stream()
                .collect(Collectors.groupingBy(SharedPlaceReference::messageId,
                        Collectors.mapping(SharedPlaceReference::placeId, Collectors.toList())));
        List<Long> placeIds = references.values().stream().flatMap(List::stream).distinct().toList();
        Map<Long, ChatPlace> cards = placeCards(tripId, placeIds);
        List<Long> postIds = rows.stream().filter(row -> "POST_SHARE".equals(row.type()))
                .map(ChatMessageRow::postId).distinct().toList();
        if (postIds.contains(null)) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
        Map<Long, PostShareData> posts = postIds.isEmpty() ? Map.of() : feeds.getPostShareDataByIds(postIds);
        return rows.stream().map(row -> {
            ChatMessage base = ChatMessage.from(row);
            if ("TEXT".equals(row.type())) {
                return base;
            }
            List<Long> ids = references.getOrDefault(row.messageId(), List.of());
            if (ids.isEmpty() || ids.size() > 5 || ("PLACE_SHARE".equals(row.type()) && ids.size() != 1)) {
                throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
            }
            SharedPost post = null;
            if ("POST_SHARE".equals(row.type())) {
                PostShareData data = posts.get(row.postId());
                post = data == null || data.deleted()
                        ? new SharedPost(row.postId(), true, null, null, null)
                        : new SharedPost(data.postId(), false, data.authorNickname(),
                                data.contentPreview(), data.thumbnailUrl());
            }
            return new ChatMessage(base.messageId(), base.tripId(), base.sender(), base.type(), null,
                    post, ids.stream().map(cards::get).toList(), base.createdAt());
        }).toList();
    }

    public Map<Long, ChatPlace> placeCards(Long tripId, List<Long> placeIds) {
        if (placeIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, PlaceSummary> summaries = places.getPlaceSummaries(placeIds);
        if (!summaries.keySet().containsAll(placeIds)) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
        Map<Long, PlanPlaceRegistration> registrations = plans.getRegistrations(tripId, placeIds);
        return summaries.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> {
            PlaceSummary place = entry.getValue();
            PlanPlaceRegistration registered = registrations.get(place.placeId());
            Registration registration = registered == null ? new Registration("UNREGISTERED", null)
                    : new Registration(registered.dayNumber() == null ? "CANDIDATE" : "DAY", registered.dayNumber());
            return new ChatPlace(place.placeId(), place.name(), place.category().name(), place.thumbnailUrl(),
                    place.latitude(), place.longitude(), registration);
        }));
    }
}
