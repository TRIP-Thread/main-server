package com.tripthread.domain.place.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.place.dto.response.PlaceListItem;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.place.mapper.PlaceMapper;
import com.tripthread.domain.place.mapper.PlaceMapper.DetailRow;
import com.tripthread.domain.place.mapper.PlaceMapper.Filter;
import com.tripthread.domain.place.mapper.PlaceMapper.ImageRow;
import com.tripthread.domain.place.mapper.PlaceMapper.PostRow;
import com.tripthread.domain.place.service.PlaceServiceImpl;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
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

@WebMvcTest(PlaceController.class)
@Import({
        PlaceServiceImpl.class, SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class PlaceControllerTest {

    private static final long USER_ID = 7L;
    private static final BigDecimal LATITUDE = new BigDecimal("33.2500000");
    private static final BigDecimal LONGITUDE = new BigDecimal("126.5000000");

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @MockitoBean private PlaceMapper mapper;

    @ParameterizedTest
    @ValueSource(strings = {"", "/12", "/12/posts"})
    void requiresAuthentication(String path) throws Exception {
        mockMvc.perform(get("/api/v1/places" + path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(mapper);
    }

    @Test
    void listsPlacesForAuthenticatedUserWithDefaultPaging() throws Exception {
        Filter filter = new Filter(null, null, null);
        when(mapper.countPlaces(filter)).thenReturn(21L);
        when(mapper.selectPlaces(USER_ID, filter, 0, 20)).thenReturn(List.of(new PlaceListItem(
                12, "바다", "제주", PlaceCategory.CAFE, "해안로", LATITUDE, LONGITUDE, "photo", true)));

        request("").andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items[0].placeId").value(12))
                .andExpect(jsonPath("$.data.items[0].bookmarked").value(true))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(true));
    }

    @Test
    void bindsAllFiltersAndReturnsEmptyItems() throws Exception {
        request("?keyword=바다&category=CAFE&region=제주&page=1&size=10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10));
        verify(mapper).countPlaces(new Filter("바다", PlaceCategory.CAFE, "제주"));
    }

    @Test
    void returnsBookmarkedPlaceWithCoordinatesAndCachedSummaryInSeoulTime() throws Exception {
        when(mapper.selectPlace(USER_ID, 12)).thenReturn(new DetailRow(
                12, "바다", "제주", PlaceCategory.CAFE, "해안로", LATITUDE, LONGITUDE, "photo",
                true, "소개", "바다 전망 카페", "INITIAL", LocalDateTime.parse("2026-12-11T12:00:00")));

        request("/12").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latitude").value(33.25))
                .andExpect(jsonPath("$.data.longitude").value(126.5))
                .andExpect(jsonPath("$.data.bookmarked").value(true))
                .andExpect(jsonPath("$.data.aiSummary.summaryText").value("바다 전망 카페"))
                .andExpect(jsonPath("$.data.aiSummary.summaryType").value("INITIAL"))
                .andExpect(jsonPath("$.data.aiSummary.generatedAt").value("2026-12-11T12:00:00+09:00"));
    }

    @Test
    void returnsCoordinatesAndExplicitNullWhenSummaryIsMissing() throws Exception {
        when(mapper.selectPlace(USER_ID, 12)).thenReturn(new DetailRow(
                12, "바다", "제주", PlaceCategory.CAFE, "해안로", LATITUDE, LONGITUDE, "photo",
                false, "소개", null, null, null));

        request("/12").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latitude").value(33.25))
                .andExpect(jsonPath("$.data.longitude").value(126.5))
                .andExpect(jsonPath("$.data.description").value("소개"))
                .andExpect(jsonPath("$.data.bookmarked").value(false))
                .andExpect(jsonPath("$.data.aiSummary").value(nullValue()));
    }

    @Test
    void returnsOwnMemberPostWithAuthorLikesAndTaggedImages() throws Exception {
        var time = LocalDateTime.parse("2026-12-11T12:30:00");
        when(mapper.existsPlace(12)).thenReturn(true);
        when(mapper.countPosts(12)).thenReturn(1L);
        when(mapper.selectPosts(USER_ID, 12, 0, 20)).thenReturn(List.of(
                new PostRow(9, false, USER_ID, "여행자", "/uploads/profiles/me.webp", "제주 여행",
                        "MULTI", 14, true, time, time)));
        when(mapper.selectImages(List.of(9L))).thenReturn(List.of(
                new ImageRow(9, 8, "/uploads/posts/cafe.webp", 1, 12, "바다", PlaceCategory.CAFE),
                new ImageRow(9, 6, "/uploads/posts/park.webp", 2, 15, "공원", PlaceCategory.ATTRACTION)));

        request("/12/posts").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].aiGenerated").value(false))
                .andExpect(jsonPath("$.data.items[0].author.userId").value(USER_ID))
                .andExpect(jsonPath("$.data.items[0].author.nickname").value("여행자"))
                .andExpect(jsonPath("$.data.items[0].author.profileImageUrl").value("/uploads/profiles/me.webp"))
                .andExpect(jsonPath("$.data.items[0].mine").value(true))
                .andExpect(jsonPath("$.data.items[0].likeCount").value(14))
                .andExpect(jsonPath("$.data.items[0].liked").value(true))
                .andExpect(jsonPath("$.data.items[0].images.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].images[0].postImageId").value(8))
                .andExpect(jsonPath("$.data.items[0].images[0].imageUrl").value("/uploads/posts/cafe.webp"))
                .andExpect(jsonPath("$.data.items[0].images[0].sortOrder").value(1))
                .andExpect(jsonPath("$.data.items[0].images[0].place.placeId").value(12))
                .andExpect(jsonPath("$.data.items[0].images[0].place.name").value("바다"))
                .andExpect(jsonPath("$.data.items[0].images[0].place.category").value("CAFE"))
                .andExpect(jsonPath("$.data.items[0].images[1].sortOrder").value(2))
                .andExpect(jsonPath("$.data.items[0].images[1].place.placeId").value(15));
    }

    @Test
    void returnsAiPostWithTaggedImagesAndViewerLike() throws Exception {
        var time = LocalDateTime.parse("2026-12-11T12:30:00");
        when(mapper.existsPlace(12)).thenReturn(true);
        when(mapper.countPosts(12)).thenReturn(2L);
        when(mapper.selectPosts(USER_ID, 12, 1, 1)).thenReturn(List.of(
                new PostRow(9, true, null, null, null, "추천", "SINGLE", 2, true, time, time)));
        when(mapper.selectImages(List.of(9L))).thenReturn(List.of(
                new ImageRow(9, 8, "img", 1, 12, "바다", PlaceCategory.CAFE)));

        request("/12/posts?page=1&size=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].aiGenerated").value(true))
                .andExpect(jsonPath("$.data.items[0].author").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].mine").value(false))
                .andExpect(jsonPath("$.data.items[0].liked").value(true))
                .andExpect(jsonPath("$.data.items[0].images[0].place.placeId").value(12))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-11T12:30:00+09:00"));
    }

    @ParameterizedTest
    @CsvSource({
            "?category=ALL, PLACE_CATEGORY_INVALID",
            "?category=cafe, PLACE_CATEGORY_INVALID",
            "?size=51, COMMON_INVALID_INPUT",
            "/12/posts?page=-1, COMMON_INVALID_INPUT",
            "/12/posts?size=0, COMMON_INVALID_INPUT",
            "/abc, COMMON_BAD_REQUEST",
            "?page=text, COMMON_BAD_REQUEST"
    })
    void rejectsInvalidRequestsBeforeQuerying(String path, String code) throws Exception {
        request(path).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/12", "/12/posts"})
    void reportsMissingPlace(String path) throws Exception {
        request(path).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"));
    }

    private ResultActions request(String path) throws Exception {
        String token = jwtTokenProvider.createAccessToken(USER_ID, "traveler@example.com", UserRole.USER);
        return mockMvc.perform(get("/api/v1/places" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
