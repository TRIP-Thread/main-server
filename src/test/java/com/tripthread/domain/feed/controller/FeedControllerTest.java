package com.tripthread.domain.feed.controller;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.feed.dto.response.CourseSummary;
import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.feed.mapper.FeedMapper;
import com.tripthread.domain.feed.mapper.FeedMapper.ImageRow;
import com.tripthread.domain.feed.mapper.FeedMapper.PostRow;
import com.tripthread.domain.feed.service.FeedServiceImpl;
import com.tripthread.domain.feed.service.PostCourseService;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(FeedController.class)
@Import({
        FeedServiceImpl.class, SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class FeedControllerTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 11, 18, 30);
    private static final ImageRow IMAGE = new ImageRow(55, 201, "a.jpg", 1, 12, "카페", PlaceCategory.CAFE,
            "해안로", "cafe.jpg");

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider jwt;
    @MockitoBean private FeedMapper mapper;
    @MockitoBean private PostCourseService courses;
    @MockitoBean private PlaceService places;

    @ParameterizedTest
    @ValueSource(strings = {"", "/55"})
    void rejectsAnonymousReads(String path) throws Exception {
        mockMvc.perform(get("/api/v1/posts" + path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(mapper);
    }

    @Test
    void defaultPageUsesAuthenticatedViewerAndSummaryShape() throws Exception {
        when(mapper.countPosts()).thenReturn(1L);
        when(mapper.selectPosts(7, 0, 20)).thenReturn(List.of(new PostRow(
                55, false, 7L, "나", "me.jpg", "여행", PostPlaceMode.SINGLE, 2, true, CREATED, CREATED.plusHours(1))));
        when(mapper.selectImages(List.of(55L))).thenReturn(List.of(IMAGE));

        when(courses.getSummaries(List.of(55L))).thenReturn(Map.of(55L, new CourseSummary(2, 7)));
        request("").andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0]").value(aMapWithSize(12)))
                .andExpect(jsonPath("$.data.items[0].courseSummary.dayCount").value(2))
                .andExpect(jsonPath("$.data.items[0].courseSummary.placeCount").value(7))
                .andExpect(jsonPath("$.data.items[0].course").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.items[0].postId").value(55))
                .andExpect(jsonPath("$.data.items[0].author.userId").value(7))
                .andExpect(jsonPath("$.data.items[0].author.profileImageUrl").value("me.jpg"))
                .andExpect(jsonPath("$.data.items[0].placeMode").value("SINGLE"))
                .andExpect(jsonPath("$.data.items[0].images[0].postImageId").value(201))
                .andExpect(jsonPath("$.data.items[0].images[0].sortOrder").value(1))
                .andExpect(jsonPath("$.data.items[0].images[0].place").value(aMapWithSize(3)))
                .andExpect(jsonPath("$.data.items[0].images[0].place.category").value("CAFE"))
                .andExpect(jsonPath("$.data.items[0].likeCount").value(2))
                .andExpect(jsonPath("$.data.items[0].liked").value(true))
                .andExpect(jsonPath("$.data.items[0].mine").value(true))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-11T18:30:00+09:00"))
                .andExpect(jsonPath("$.data.items[0].updatedAt").value("2026-12-11T19:30:00+09:00"));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 50})
    void acceptsPageSizeBoundaries(int size) throws Exception {
        request("?page=1&size=" + size).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(size))
                .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test
    void courseDetailExposesOnlySelectedDaysAndOrderedPlaces() throws Exception {
        when(mapper.selectPost(7, 55)).thenReturn(new PostRow(
                55, false, 8L, "작성자", null, "여행", PostPlaceMode.SINGLE, 0, false, CREATED, CREATED));
        when(mapper.selectCoursePlaces(55)).thenReturn(List.of(
                new FeedMapper.CourseRow(2, 1, 18L, "공원", PlaceCategory.ATTRACTION),
                new FeedMapper.CourseRow(2, 2, 11L, "카페", PlaceCategory.CAFE)));
        request("/55").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseSummary").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.course").value(aMapWithSize(1)))
                .andExpect(jsonPath("$.data.course.days[0]").value(aMapWithSize(2)))
                .andExpect(jsonPath("$.data.course.days[0].dayNumber").value(2))
                .andExpect(jsonPath("$.data.course.days[0].places[1]").value(aMapWithSize(4)))
                .andExpect(jsonPath("$.data.course.days[0].places[1].placeId").value(11))
                .andExpect(jsonPath("$.data.course.days[0].places[1].name").value("카페"))
                .andExpect(jsonPath("$.data.course.days[0].places[1].category").value("CAFE"))
                .andExpect(jsonPath("$.data.course.days[0].places[1].visitOrder").value(2));
    }

    @Test
    void aiDetailIncludesPlaceExtrasAndExplicitNullAuthor() throws Exception {
        when(mapper.selectPost(7, 55)).thenReturn(new PostRow(
                55, true, null, null, null, "추천", PostPlaceMode.SINGLE, 1, true, CREATED, CREATED));
        when(mapper.selectImages(List.of(55L))).thenReturn(List.of(IMAGE));

        request("/55").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aiGenerated").value(true))
                .andExpect(jsonPath("$.data.course").value(nullValue()))
                .andExpect(jsonPath("$.data.author").value(nullValue()))
                .andExpect(jsonPath("$.data.mine").value(false))
                .andExpect(jsonPath("$.data.liked").value(true))
                .andExpect(jsonPath("$.data.images[0].place.address").value("해안로"))
                .andExpect(jsonPath("$.data.images[0].place.thumbnailUrl").value("cafe.jpg"));
    }

    @Test
    void hiddenPostReturnsFeedError() throws Exception {
        request("/99").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FEED_POST_NOT_FOUND"));
    }

    @ParameterizedTest
    @CsvSource({"?page=-1, COMMON_INVALID_INPUT", "?size=0, COMMON_INVALID_INPUT",
            "?size=51, COMMON_INVALID_INPUT", "?page=text, COMMON_BAD_REQUEST", "/abc, COMMON_BAD_REQUEST"})
    void rejectsInvalidRequests(String path, String code) throws Exception {
        request(path).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(mapper);
    }

    private ResultActions request(String path) throws Exception {
        String token = jwt.createAccessToken(7L, "traveler@example.com", UserRole.USER);
        return mockMvc.perform(get("/api/v1/posts" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
