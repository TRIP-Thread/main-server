package com.tripthread.domain.user.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.feed.service.PostCourseService;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.domain.user.dto.response.UserPostSummaryResponse.PlaceMode;
import com.tripthread.domain.user.dto.response.UserProfileResponse;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserQueryMapper;
import com.tripthread.domain.user.mapper.UserQueryMapper.ImageRow;
import com.tripthread.domain.user.mapper.UserQueryMapper.MyProfileRow;
import com.tripthread.domain.user.mapper.UserQueryMapper.PostRow;
import com.tripthread.domain.user.service.UserQueryServiceImpl;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(UserController.class)
@Import({
        UserQueryServiceImpl.class, SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class UserControllerTest {

    private static final String USERS = "/api/v1/users";
    private static final LocalDateTime CREATED = LocalDateTime.parse("2026-12-11T19:02:00");
    private static final UserSummary VIEWER = new UserSummary(7L, "제주러버", null);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider tokens;

    @MockitoBean
    private UserQueryMapper queries;

    @MockitoBean
    private PostCourseService courses;

    @ParameterizedTest
    @ValueSource(strings = {"/me", "/search", "/8", "/8/posts"})
    void requiresAuthentication(String path) throws Exception {
        mockMvc.perform(get(USERS + path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(queries);
    }

    @Test
    void returnsOnlyAuthenticatedUsersOwnAccountAndCounts() throws Exception {
        when(queries.selectMyProfile(7L)).thenReturn(Optional.of(new MyProfileRow(
                7L, "me@example.test", "제주러버", null, UserRole.USER, 5, 8, CREATED)));

        mockMvc.perform(authenticated("/me").param("userId", "8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(7))
                .andExpect(jsonPath("$.data.email").value("me@example.test"))
                .andExpect(jsonPath("$.data.nickname").value("제주러버"))
                .andExpect(jsonPath("$.data.profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.postCount").value(5))
                .andExpect(jsonPath("$.data.bookmarkedPlaceCount").value(8))
                .andExpect(jsonPath("$.data.createdAt").value("2026-12-11T19:02:00+09:00"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/me", "/7", "/7/posts", "/8", "/8/posts", "/search"})
    void rejectsWithdrawnViewerWithValidAccessToken(String path) throws Exception {
        mockMvc.perform(authenticated(path).param("nickname", "제주"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    }

    @Test
    void searchesWithoutViewerByDefaultAndReturnsOnlyPublicSummaries() throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.countUsers("제주", 7L)).thenReturn(1L);
        when(queries.selectUsers("제주", 7L, 0, 20)).thenReturn(List.of(new UserSummary(8L, "제주가자", null)));

        mockMvc.perform(authenticated("/search").param("nickname", "제주"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].userId").value(8))
                .andExpect(jsonPath("$.data.items[0].nickname").value("제주가자"))
                .andExpect(jsonPath("$.data.items[0].profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].email").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void includesViewerWhenRequestedAndBindsPagination() throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.countUsers("제주", null)).thenReturn(3L);
        when(queries.selectUsers("제주", null, 1, 1)).thenReturn(List.of(VIEWER));

        mockMvc.perform(authenticated("/search").param("nickname", "제주").param("excludeMe", "false")
                        .param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].userId").value(7))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(true));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t", "　"})
    void requiresNonBlankNickname(String nickname) throws Exception {
        var request = authenticated("/search");
        if (nickname != null) {
            request.param("nickname", nickname);
        }
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[0].field").value("nickname"))
                .andExpect(jsonPath("$.errors[0].reason").value("닉네임은 필수입니다."));
        verifyNoInteractions(queries);
    }

    @ParameterizedTest
    @ValueSource(ints = {51, 100})
    void returnsEmptyPageForLongSearchTerms(int length) throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        mockMvc.perform(authenticated("/search").param("nickname", "%".repeat(length)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "size,0", "size,51"})
    void rejectsInvalidPagingOnBothLists(String name, String value) throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.selectProfile(7L)).thenReturn(Optional.of(new UserProfileResponse(7L, "제주러버", null, 3)));

        for (String path : List.of("/search", "/7/posts", "/8/posts")) {
            mockMvc.perform(authenticated(path).param("nickname", "제주").param(name, value))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        }
        verify(queries, times(2)).existsActiveUser(7L);
        verify(queries).selectProfile(7L);
        verifyNoMoreInteractions(queries);
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "size,0", "size,51"})
    void rejectsWithdrawnViewerBeforeValidatingPaging(String name, String value) throws Exception {
        for (String path : List.of("/search", "/7/posts", "/8/posts")) {
            mockMvc.perform(authenticated(path).param("nickname", "제주").param(name, value))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        }
        verify(queries, times(2)).existsActiveUser(7L);
        verify(queries).selectProfile(7L);
        verifyNoMoreInteractions(queries);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/search?nickname=test&page=text", "/search?nickname=test&size=1.5",
            "/search?nickname=test&page=2147483648", "/search?nickname=test&excludeMe=invalid",
            "/8/posts?page=text", "/8/posts?size=1.5", "/8/posts?page=2147483648", "/abc", "/abc/posts"
    })
    void rejectsMalformedParametersWithoutExposingJavaTypes(String path) throws Exception {
        mockMvc.perform(authenticated(path))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"))
                .andExpect(jsonPath("$.errors").doesNotHaveJsonPath())
                .andExpect(content().string(not(containsString("java.lang."))));
        verifyNoInteractions(queries);
    }

    @Test
    void publicProfileOmitsPrivateFields() throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.selectProfile(8L)).thenReturn(Optional.of(new UserProfileResponse(8L, "작가", "/a.jpg", 2)));

        mockMvc.perform(authenticated("/8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(8))
                .andExpect(jsonPath("$.data.nickname").value("작가"))
                .andExpect(jsonPath("$.data.profileImageUrl").value("/a.jpg"))
                .andExpect(jsonPath("$.data.postCount").value(2))
                .andExpect(jsonPath("$.data.email").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.role").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.bookmarkedPlaceCount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.createdAt").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/8", "/8/posts"})
    void withdrawnAuthorIsNotFound(String path) throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.selectProfile(8L)).thenReturn(Optional.empty());

        mockMvc.perform(authenticated(path))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    @Test
    void returnsFeedSummaryWithImagePlaceAndViewerFlags() throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.selectProfile(8L)).thenReturn(Optional.of(new UserProfileResponse(8L, "작가", null, 1)));
        when(queries.selectPosts(8, 7, 0, 20)).thenReturn(List.of(
                new PostRow(55, false, "바다", PlaceMode.SINGLE, 3, true, CREATED, CREATED.plusHours(1))));
        when(queries.selectImages(List.of(55L))).thenReturn(List.of(
                new ImageRow(55, 201, "/sea.jpg", 1, 12, "협재", PlaceCategory.ATTRACTION)));

        mockMvc.perform(authenticated("/8/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].postId").value(55))
                .andExpect(jsonPath("$.data.items[0].aiGenerated").value(false))
                .andExpect(jsonPath("$.data.items[0].author.userId").value(8))
                .andExpect(jsonPath("$.data.items[0].author.nickname").value("작가"))
                .andExpect(jsonPath("$.data.items[0].author.profileImageUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].author.email").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.items[0].content").value("바다"))
                .andExpect(jsonPath("$.data.items[0].placeMode").value("SINGLE"))
                .andExpect(jsonPath("$.data.items[0].images[0].postImageId").value(201))
                .andExpect(jsonPath("$.data.items[0].images[0].imageUrl").value("/sea.jpg"))
                .andExpect(jsonPath("$.data.items[0].images[0].sortOrder").value(1))
                .andExpect(jsonPath("$.data.items[0].images[0].place.placeId").value(12))
                .andExpect(jsonPath("$.data.items[0].images[0].place.name").value("협재"))
                .andExpect(jsonPath("$.data.items[0].images[0].place.category").value("ATTRACTION"))
                .andExpect(jsonPath("$.data.items[0].likeCount").value(3))
                .andExpect(jsonPath("$.data.items[0].liked").value(true))
                .andExpect(jsonPath("$.data.items[0].mine").value(false))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-11T19:02:00+09:00"))
                .andExpect(jsonPath("$.data.items[0].updatedAt").value("2026-12-11T20:02:00+09:00"));
    }

    @Test
    void appliesExplicitPaginationToOwnPosts() throws Exception {
        when(queries.selectProfile(7L)).thenReturn(Optional.of(new UserProfileResponse(7L, "제주러버", null, 3)));
        when(queries.selectPosts(7, 7, 2, 2)).thenReturn(List.of(
                new PostRow(9, false, "여행", PlaceMode.SINGLE, 0, false, CREATED, CREATED)));

        mockMvc.perform(authenticated("/7/posts").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.data.items[0].postId").value(9))
                .andExpect(jsonPath("$.data.items[0].mine").value(true));
    }

    @Test
    void returnsEmptyListForAuthorWithNoPosts() throws Exception {
        when(queries.existsActiveUser(7L)).thenReturn(true);
        when(queries.selectProfile(8L)).thenReturn(Optional.of(new UserProfileResponse(8L, "작가", null, 0)));

        mockMvc.perform(authenticated("/8/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    private MockHttpServletRequestBuilder authenticated(String path) {
        String token = tokens.createAccessToken(VIEWER.userId(), "me@example.test", UserRole.USER);
        return get(USERS + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
}
