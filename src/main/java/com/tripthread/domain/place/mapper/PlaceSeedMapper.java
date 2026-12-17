package com.tripthread.domain.place.mapper;

import com.tripthread.domain.place.dto.PlaceSeed;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PlaceSeedMapper {

    record PlaceId(String externalId, long id) {}

    void insertOrUpdatePlaces(@Param("places") List<PlaceSeed> places);

    List<PlaceId> selectPlaceIdsByExternalIds(@Param("ids") List<String> ids);

    Set<String> selectDescribedExternalIds(@Param("ids") List<String> ids);

    int updateMissingDescription(@Param("externalId") String externalId, @Param("description") String description);
}
