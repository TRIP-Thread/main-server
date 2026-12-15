package com.tripthread.domain.trip.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripMemberMapper {

    void insert(@Param("tripId") Long tripId, @Param("userId") Long userId);

    boolean existsActiveMember(@Param("tripId") Long tripId, @Param("userId") Long userId);
}
