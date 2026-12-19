package com.tripthread.domain.plan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlanPlaceMapper {

    void movePlacesOutsidePeriodToCandidates(@Param("tripId") Long tripId, @Param("totalDays") long totalDays);
}
