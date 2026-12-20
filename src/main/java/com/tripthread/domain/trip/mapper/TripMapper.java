package com.tripthread.domain.trip.mapper;

import com.tripthread.domain.trip.domain.Trip;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripMapper {

    void insert(Trip trip);

    Trip findActiveById(Long tripId);

    Trip findActiveByIdForUpdate(Long tripId);

    void softDelete(Long tripId);

    int incrementPlanningVersionIfMatches(
            @Param("tripId") Long tripId, @Param("expectedVersion") long expectedVersion
    );
}
