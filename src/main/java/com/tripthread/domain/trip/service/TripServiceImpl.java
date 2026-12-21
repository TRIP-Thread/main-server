package com.tripthread.domain.trip.service;

import com.tripthread.domain.plan.service.PlanPlaceService;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.dto.response.UpdateTripPeriodResponse;
import com.tripthread.domain.trip.event.TripMembershipEnded;
import com.tripthread.domain.trip.mapper.TripMapper;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TripServiceImpl implements TripService {

    private final TripMapper tripMapper;
    private final TripMemberMapper tripMemberMapper;
    private final TripDepartureCoordinator departureCoordinator;
    private final PlanPlaceService planPlaceService;
    private final ApplicationEventPublisher events;

    @Override
    @Transactional
    public CreateTripResponse createTrip(Long userId, CreateTripRequest request) {
        validateDateRange(request.startDate(), request.endDate());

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
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UpdateTripPeriodResponse updateTripPeriod(Long tripId, Long userId, UpdateTripPeriodRequest request) {
        validateDateRange(request.startDate(), request.endDate());
        Trip trip = requireActiveMemberForUpdate(tripId, userId);
        long expectedVersion = request.expectedVersion();
        int updated = tripMapper.updatePeriodIfVersionMatches(
                tripId, request.startDate(), request.endDate(), expectedVersion
        );
        if (updated == 0) {
            throw new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT,
                    Map.of("currentVersion", trip.getPlanningVersion()));
        }

        long totalDays = Trip.countDays(request.startDate(), request.endDate());
        if (totalDays < trip.getTotalDays()) {
            planPlaceService.movePlacesOutsidePeriodToCandidates(tripId, totalDays);
        }
        return new UpdateTripPeriodResponse(
                tripId, request.startDate(), request.endDate(), totalDays, expectedVersion + 1
        );
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void leaveTrip(Long tripId, Long userId) {
        departureCoordinator.executeDeparture(tripId, userId, () -> {
            requireActiveMemberForUpdate(tripId, userId);
            if (!markMemberLeft(tripId, userId)) {
                throw new BusinessException(ErrorCode.TRIP_FORBIDDEN);
            }
        });
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leaveAllTripsOnWithdraw(Long userId) {
        List<Long> tripIds = tripMemberMapper.findActiveTripIdsByUser(userId);
        // Register every departure before taking any trip row locks.
        tripIds.forEach(tripId -> departureCoordinator.registerDepartureInCurrentTransaction(tripId, userId));
        for (Long tripId : tripIds) {
            if (lockActiveTrip(tripId)) {
                markMemberLeft(tripId, userId);
            }
        }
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
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public <T> T executeInvitationAcceptance(Supplier<T> action) {
        return departureCoordinator.executeAcceptance(action);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmInvitationAcceptance(Long tripId) {
        departureCoordinator.confirmAcceptance(tripId, () -> tripMemberMapper.findSoleActiveMemberId(tripId));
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

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long incrementPlanningVersion(Trip lockedTrip, long expectedVersion) {
        if (tripMapper.incrementPlanningVersionIfMatches(lockedTrip.getId(), expectedVersion) == 0) {
            throw new BusinessException(
                    ErrorCode.PLAN_VERSION_CONFLICT, Map.of("currentVersion", lockedTrip.getPlanningVersion())
            );
        }
        return expectedVersion + 1;
    }

    private boolean markMemberLeft(Long tripId, Long userId) {
        if (tripMemberMapper.markLeft(tripId, userId) == 0) {
            return false;
        }
        boolean deleted = tripMemberMapper.findAnyActiveMemberForUpdate(tripId) == null;
        if (deleted) {
            // The trip is also the deletion root for its shared plan (ERD-01).
            tripMapper.softDelete(tripId);
        }
        events.publishEvent(new TripMembershipEnded(
                tripId, userId, tripMemberMapper.selectJoinedAt(tripId, userId), deleted
        ));
        return true;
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

    private static void validateDateRange(LocalDate startDate, LocalDate endDate) {
        if (endDate.isBefore(startDate)) {
            throw new BusinessException(ErrorCode.TRIP_INVALID_DATE_RANGE);
        }
    }
}
