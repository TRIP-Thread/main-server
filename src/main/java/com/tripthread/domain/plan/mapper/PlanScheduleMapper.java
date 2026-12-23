package com.tripthread.domain.plan.mapper;

import com.tripthread.domain.plan.domain.PlanPlacement;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlanScheduleMapper {

    List<PlanPlace> selectPlaces(Long tripId);

    List<PlanPlacement> selectDayPlacements(Long tripId);

    boolean existsPlace(Long placeId);

    void moveAllDayPlacesToCandidates(Long tripId);

    void upsertPlacements(
            @Param("tripId") Long tripId, @Param("userId") Long userId,
            @Param("placements") List<PlanPlacement> placements
    );

    List<Long> selectDayPlaceIds(@Param("tripId") Long tripId, @Param("dayNumber") int dayNumber);

    void updateVisitOrders(
            @Param("tripId") Long tripId, @Param("dayNumber") int dayNumber,
            @Param("placeIds") List<Long> placeIds
    );

    PlanPlacement selectPlacement(@Param("tripId") Long tripId, @Param("placeId") Long placeId);

    void updatePlacement(
            @Param("tripId") Long tripId, @Param("placeId") Long placeId,
            @Param("dayNumber") Integer dayNumber, @Param("visitOrder") Integer visitOrder
    );

    void deletePlacement(@Param("tripId") Long tripId, @Param("placeId") Long placeId);

    void compactVisitOrders(
            @Param("tripId") Long tripId, @Param("dayNumber") int dayNumber,
            @Param("removedOrder") int removedOrder
    );

    int nextVisitOrder(@Param("tripId") Long tripId, @Param("dayNumber") int dayNumber);

    void insertPlace(
            @Param("tripId") Long tripId,
            @Param("placeId") Long placeId,
            @Param("dayNumber") Integer dayNumber,
            @Param("visitOrder") Integer visitOrder,
            @Param("userId") Long userId
    );
}
