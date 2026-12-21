package com.tripthread.domain.plan.mapper;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlanScheduleMapper {

    List<PlanPlace> selectPlaces(Long tripId);

    boolean existsPlace(Long placeId);

    int nextVisitOrder(@Param("tripId") Long tripId, @Param("dayNumber") int dayNumber);

    void insertPlace(
            @Param("tripId") Long tripId,
            @Param("placeId") Long placeId,
            @Param("dayNumber") Integer dayNumber,
            @Param("visitOrder") Integer visitOrder,
            @Param("userId") Long userId
    );
}
