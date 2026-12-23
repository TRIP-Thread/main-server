package com.tripthread.domain.plan.mapper;

import com.tripthread.domain.plan.dto.response.PlanPlaceRegistration;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlanRegistrationMapper {
    List<PlanPlaceRegistration> selectRegistrations(
            @Param("tripId") Long tripId, @Param("placeIds") List<Long> placeIds
    );
}
