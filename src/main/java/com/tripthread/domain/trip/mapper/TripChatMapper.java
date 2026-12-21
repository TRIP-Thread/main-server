package com.tripthread.domain.trip.mapper;

import com.tripthread.domain.trip.dto.response.TripChatMembership;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripChatMapper {
    TripChatMembership selectMembership(@Param("tripId") Long tripId, @Param("userId") Long userId);

    int advanceRead(
            @Param("tripId") Long tripId, @Param("member") TripChatMembership member,
            @Param("messageId") Long messageId
    );
}
