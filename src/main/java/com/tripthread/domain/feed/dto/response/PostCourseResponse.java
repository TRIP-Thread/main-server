package com.tripthread.domain.feed.dto.response;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.util.List;

public record PostCourseResponse(List<CourseDay> days) {

    public record CourseDay(int dayNumber, List<CoursePlace> places) {
    }

    public record CoursePlace(long placeId, String name, PlaceCategory category, int visitOrder) {
    }
}
