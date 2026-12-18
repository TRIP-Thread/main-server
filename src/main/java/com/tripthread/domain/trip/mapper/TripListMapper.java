package com.tripthread.domain.trip.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TripListMapper {

    boolean existsPlace(Long placeId);

    long countActiveTrips(Long userId);

    List<TripListRow> selectActiveTripPage(
            @Param("userId") Long userId,
            @Param("offset") long offset,
            @Param("size") int size,
            @Param("placeId") Long placeId
    );
}
