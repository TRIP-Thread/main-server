package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.feed.mapper.FeedMapper;
import com.tripthread.domain.feed.mapper.FeedMapper.CourseCount;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PostCourseServiceImpl implements PostCourseService {

    private final FeedMapper mapper;

    @Override
    @Transactional(readOnly = true)
    public Map<Long, CourseSummary> getSummaries(List<Long> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return mapper.selectCourseCounts(postIds).stream().collect(Collectors.toUnmodifiableMap(
                CourseCount::postId, row -> new CourseSummary(row.dayCount(), row.placeCount())));
    }
}
