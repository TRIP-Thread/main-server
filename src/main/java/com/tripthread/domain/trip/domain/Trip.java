package com.tripthread.domain.trip.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Trip {

    private Long id;
    private String title;
    private LocalDate startDate;
    private LocalDate endDate;
    private long planningVersion;
    private Long createdByUserId;

    public long getTotalDays() {
        return countDays(startDate, endDate);
    }

    public static long countDays(LocalDate startDate, LocalDate endDate) {
        return ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }
}
