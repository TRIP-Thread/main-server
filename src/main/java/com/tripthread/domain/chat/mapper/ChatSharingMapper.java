package com.tripthread.domain.chat.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatSharingMapper {
    void insertReferences(
            @Param("tripId") Long tripId, @Param("messageId") Long messageId, @Param("placeIds") List<Long> placeIds
    );

    List<SharedPlaceReference> selectReferences(
            @Param("tripId") Long tripId, @Param("messageIds") List<Long> messageIds
    );

    long countSharedPlaces(Long tripId);

    List<SharedPlaceRow> selectSharedPlaces(
            @Param("tripId") Long tripId, @Param("offset") long offset, @Param("size") int size
    );
}
