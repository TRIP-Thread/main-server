package com.tripthread.domain.ai.mapper;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot;
import com.tripthread.domain.ai.enums.AiItineraryStatus;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AiItineraryMapper {

    Optional<ItineraryRow> selectById(@Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId);

    List<PlaceRow> selectPlaces(@Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId);

    List<AiItinerarySnapshot.Placement> selectPlacements(
            @Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId);

    List<SavedRow> selectSavedList(@Param("tripId") Long tripId, @Param("limit") int limit);

    int countSaved(Long tripId);

    int updateDraftToSaved(@Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId,
                           @Param("userId") Long userId, @Param("title") String title);

    int updateSavedTitle(@Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId,
                         @Param("title") String title);

    int deleteSaved(@Param("tripId") Long tripId, @Param("aiItineraryId") Long aiItineraryId);

    record ItineraryRow(
            Long aiItineraryId, Long tripId, Long baseItineraryId, AiItineraryStatus status, String title,
            int totalDays, String userPrompt, String summaryReason, LocalDateTime savedAt, LocalDateTime createdAt
    ) {
    }

    record SavedRow(
            Long aiItineraryId, String title, int totalDays, int placeCount, String summaryReason,
            String savedByNickname, LocalDateTime savedAt, LocalDateTime createdAt
    ) {
    }

    record PlaceRow(
            int dayNumber, int visitOrder, Long placeId, String name, PlaceCategory category,
            String thumbnailUrl, BigDecimal latitude, BigDecimal longitude, String reason
    ) {
    }
}
