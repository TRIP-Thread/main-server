package com.tripthread.domain.chat.service;

import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.SharedPlaceItem;
import com.tripthread.global.response.PageResponse;

public interface ChatSharingService {
    ChatMessage share(Long tripId, Long userId, ShareMessageRequest request);

    PageResponse<SharedPlaceItem> getSharedPlaces(Long tripId, Long userId, int page, int size);
}
