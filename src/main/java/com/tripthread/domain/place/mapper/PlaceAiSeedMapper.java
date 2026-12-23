package com.tripthread.domain.place.mapper;

import com.tripthread.domain.place.dto.SeedPlace;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("bootstrap")
public interface PlaceAiSeedMapper {
    List<SeedPlace> selectPlaces(@Param("missingOnly") boolean missingOnly);

    SeedPlace lockPlace(@Param("id") long id);

    Long lockFeedAnchor();

    int insertMissingSummary(@Param("placeId") long placeId, @Param("text") String text, @Param("model") String model);
}
