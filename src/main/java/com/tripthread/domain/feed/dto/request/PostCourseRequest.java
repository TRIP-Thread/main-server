package com.tripthread.domain.feed.dto.request;

import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record PostCourseRequest(Long tripId, Long expectedVersion, List<CourseDayRequest> days) {

    public record CourseDayRequest(Integer dayNumber, List<Long> placeIds) {
    }

    // 잘못된 입력을 미첨부로 간주하거나 문자열·실수를 정수로 변환하지 않는다.
    static PostCourseRequest read(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        List<CourseDayRequest> days = new ArrayList<>();
        JsonNode selected = node.path("days");
        if (selected.isArray()) {
            for (JsonNode day : selected) {
                JsonNode number = day.path("dayNumber");
                Integer dayNumber = number.isIntegralNumber() && number.canConvertToInt() ? number.intValue() : null;
                days.add(new CourseDayRequest(dayNumber, CreatePostRequest.readPlaceIds(day.path("placeIds"))));
            }
        }
        return new PostCourseRequest(integer(node.path("tripId")), integer(node.path("expectedVersion")), days);
    }

    private static Long integer(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong() ? value.longValue() : null;
    }

    public void validate() {
        if (tripId == null || tripId < 1 || expectedVersion == null || expectedVersion < 0
                || days == null || days.isEmpty()) {
            throw new BusinessException(ErrorCode.FEED_COURSE_INVALID);
        }
        int previous = 0;
        var seen = new HashSet<Long>();
        for (CourseDayRequest day : days) {
            if (day == null || day.dayNumber() == null || day.dayNumber() <= previous
                    || day.placeIds() == null || day.placeIds().isEmpty()) {
                throw new BusinessException(ErrorCode.FEED_COURSE_INVALID);
            }
            for (Long placeId : day.placeIds()) {
                if (placeId == null || placeId < 1 || !seen.add(placeId)) {
                    throw new BusinessException(ErrorCode.FEED_COURSE_INVALID);
                }
            }
            previous = day.dayNumber();
        }
    }
}
