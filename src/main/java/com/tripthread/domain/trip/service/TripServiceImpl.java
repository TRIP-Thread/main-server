package com.tripthread.domain.trip.service;

import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.mapper.TripMapper;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TripServiceImpl implements TripService {

    private final TripMapper tripMapper;
    private final TripMemberMapper tripMemberMapper;

    @Override
    @Transactional
    public CreateTripResponse createTrip(Long userId, CreateTripRequest request) {
        if (request.endDate().isBefore(request.startDate())) {
            throw new BusinessException(ErrorCode.TRIP_INVALID_DATE_RANGE);
        }

        Trip trip = Trip.builder()
                .title(request.title())
                .startDate(request.startDate())
                .endDate(request.endDate())
                .createdByUserId(userId)
                .build();
        tripMapper.insert(trip);
        tripMemberMapper.insert(trip.getId(), userId);
        return CreateTripResponse.from(trip);
    }

    @Override
    public Trip requireActiveMember(Long tripId, Long userId) {
        return checkMembership(tripMapper.findActiveById(tripId), userId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Trip requireActiveMemberForUpdate(Long tripId, Long userId) {
        return checkMembership(tripMapper.findActiveByIdForUpdate(tripId), userId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockActiveTrip(Long tripId) {
        return tripMapper.findActiveByIdForUpdate(tripId) != null;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void activateInvitedMember(Long tripId, Long userId, LocalDateTime joinedAt) {
        tripMemberMapper.insertOrReactivate(tripId, userId, joinedAt);
    }

    @Override
    public boolean isActiveMember(Long tripId, Long userId) {
        return tripMemberMapper.existsActiveMember(tripId, userId);
    }

    private Trip checkMembership(Trip trip, Long userId) {
        if (trip == null) {
            throw new BusinessException(ErrorCode.TRIP_NOT_FOUND);
        }
        if (!isActiveMember(trip.getId(), userId)) {
            throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
        }
        return trip;
    }
}
