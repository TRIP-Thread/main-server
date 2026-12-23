package com.tripthread.domain.chat.service;

import com.tripthread.domain.chat.domain.StoredChatMessage;
import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.SharedPlaceItem;
import com.tripthread.domain.chat.event.ChatMessageCommitted;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.chat.mapper.SharedPlaceRow;
import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import jakarta.validation.Validator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatSharingServiceImpl implements ChatSharingService {
    private final TripService trips;
    private final ChatMapper messages;
    private final ChatSharingMapper sharing;
    private final PlaceService places;
    private final FeedService feeds;
    private final ChatMessageAssembler assembler;
    private final Validator validator;
    private final ApplicationEventPublisher events;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatMessage share(Long tripId, Long userId, ShareMessageRequest request) {
        trips.requireActiveMemberForUpdate(tripId, userId);
        // Map semantic DTO violations to the sharing contract's domain error.
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new BusinessException(ErrorCode.CHAT_SHARE_TARGET_INVALID);
        }
        List<Long> placeIds;
        if ("PLACE_SHARE".equals(request.type())) {
            if (!places.getPlaceSummaries(List.of(request.placeId())).containsKey(request.placeId())) {
                throw new BusinessException(ErrorCode.CHAT_SHARE_TARGET_INVALID);
            }
            placeIds = List.of(request.placeId());
        } else {
            PostShareData post = feeds.getPostShareData(request.postId());
            if (post == null || post.deleted()) {
                throw new BusinessException(ErrorCode.CHAT_SHARE_TARGET_INVALID);
            }
            placeIds = post.placeIds().stream().distinct().toList();
            if (placeIds.isEmpty() || placeIds.size() > 5) {
                throw new BusinessException(ErrorCode.CHAT_SHARE_TARGET_INVALID);
            }
        }
        StoredChatMessage stored = StoredChatMessage.builder().tripId(tripId).senderUserId(userId)
                .type(request.type()).postId(request.postId()).build();
        messages.insertShare(stored);
        sharing.insertReferences(tripId, stored.getId(), placeIds);
        ChatMessage message = assembler.assemble(tripId, List.of(messages.selectById(stored.getId()))).getFirst();
        events.publishEvent(new ChatMessageCommitted(message));
        return message;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResponse<SharedPlaceItem> getSharedPlaces(Long tripId, Long userId, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        trips.requireActiveMember(tripId, userId);
        long total = sharing.countSharedPlaces(tripId);
        long offset = (long) page * size;
        if (offset >= total) {
            return PageResponse.of(List.of(), page, size, total);
        }
        List<SharedPlaceRow> rows = sharing.selectSharedPlaces(tripId, offset, size);
        var cards = assembler.placeCards(tripId, rows.stream().map(SharedPlaceRow::placeId).toList());
        List<SharedPlaceItem> items = rows.stream()
                .map(row -> SharedPlaceItem.from(cards.get(row.placeId()), row.lastSharedAt())).toList();
        return PageResponse.of(items, page, size, total);
    }
}
