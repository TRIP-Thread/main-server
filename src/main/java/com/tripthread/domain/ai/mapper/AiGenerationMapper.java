package com.tripthread.domain.ai.mapper;

import com.tripthread.domain.ai.dto.GeneratedItinerary.Visit;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AiGenerationMapper {

    LocalDateTime nowInSeoul();

    int expireRunning(@Param("tripId") Long tripId, @Param("cutoff") LocalDateTime cutoff);

    boolean hasRunning(Long tripId);

    int countSince(@Param("userId") Long userId, @Param("since") LocalDateTime since);

    void insertCall(NewCall call);

    int succeed(@Param("id") long id, @Param("duration") int duration, @Param("ttl") int ttlSeconds);

    int fail(@Param("id") long id, @Param("duration") int duration, @Param("timeout") boolean timeout,
             @Param("reason") String reason);

    void insertDraft(NewDraft draft);

    int insertVisits(@Param("id") Long id, @Param("visits") List<Visit> visits);

    @Getter
    @RequiredArgsConstructor
    class NewCall {
        @Setter private Long id;
        private final Long tripId;
        private final Long userId;
        private final String model;
        private final LocalDateTime createdAt;
    }

    @Getter
    @RequiredArgsConstructor
    class NewDraft {
        @Setter private Long id;
        private final Long tripId;
        private final Long userId;
        private final Long baseItineraryId;
        private final String userPrompt;
        private final long totalDays;
        private final String title;
        private final String summaryReason;
    }
}
