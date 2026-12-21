package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import com.tripthread.domain.trip.mapper.TripChatMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TripChatServiceImpl implements TripChatService {
    private final TripService tripService;
    private final TripChatMapper mapper;

    @Override
    public TripChatMembership getMembership(Long tripId, Long userId) {
        tripService.requireActiveMember(tripId, userId);
        TripChatMembership member = mapper.selectMembership(tripId, userId);
        if (member == null) {
            throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
        }
        return member;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TripChatMembership advanceRead(Long tripId, TripChatMembership member, Long messageId) {
        mapper.advanceRead(tripId, member, messageId);
        return getMembership(tripId, member.userId());
    }
}
