package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import java.util.List;
import java.util.Map;

public interface PostCourseService {

    /** 조회 가능한 게시물 한 페이지에서 코스가 있는 글만 집계한다. */
    Map<Long, CourseSummary> getSummaries(List<Long> postIds);
}
