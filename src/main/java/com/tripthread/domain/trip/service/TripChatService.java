package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.dto.response.TripChatMembership;

public interface TripChatService {
    TripChatMembership getMembership(Long tripId, Long userId);

    TripChatMembership advanceRead(Long tripId, TripChatMembership member, Long messageId);
}
