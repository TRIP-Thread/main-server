package com.tripthread.domain.trip.mapper;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripMemberMapper {

    void insert(@Param("tripId") Long tripId, @Param("userId") Long userId);

    void insertOrReactivate(
            @Param("tripId") Long tripId,
            @Param("userId") Long userId,
            @Param("joinedAt") LocalDateTime joinedAt
    );

    boolean existsActiveMember(@Param("tripId") Long tripId, @Param("userId") Long userId);

    List<TripMemberRow> selectActiveMembers(Long tripId);

    LocalDateTime selectJoinedAt(@Param("tripId") Long tripId, @Param("userId") Long userId);

    int markLeft(@Param("tripId") Long tripId, @Param("userId") Long userId);

    Long findAnyActiveMemberForUpdate(Long tripId);

    Long findSoleActiveMemberId(Long tripId);

    List<Long> findActiveTripIdsByUser(Long userId);
}
