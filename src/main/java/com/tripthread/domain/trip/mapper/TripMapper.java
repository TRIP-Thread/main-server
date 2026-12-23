package com.tripthread.domain.trip.mapper;

import com.tripthread.domain.trip.domain.Trip;
import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripMapper {

    void insert(Trip trip);

    Trip findActiveById(Long tripId);

    Trip findActiveByIdForUpdate(Long tripId);

    int updatePeriodIfVersionMatches(
            @Param("tripId") Long tripId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("expectedVersion") long expectedVersion
    );

    void softDelete(Long tripId);

    int incrementPlanningVersionIfMatches(
            @Param("tripId") Long tripId, @Param("expectedVersion") long expectedVersion
    );
}
