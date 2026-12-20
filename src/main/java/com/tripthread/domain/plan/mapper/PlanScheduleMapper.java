package com.tripthread.domain.plan.mapper;

import com.tripthread.domain.plan.dto.response.PlanPlace;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PlanScheduleMapper {

    List<PlanPlace> selectPlaces(Long tripId);
}
