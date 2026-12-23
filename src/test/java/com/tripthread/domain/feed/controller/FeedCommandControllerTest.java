package com.tripthread.domain.feed.controller;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.enums.PostPlaceMode;
import com.tripthread.domain.feed.mapper.FeedCommandMapper;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.LockedPost;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewCoursePlace;
import com.tripthread.domain.feed.mapper.FeedCommandMapper.NewPost;
import com.tripthread.domain.feed.service.FeedCommandServiceImpl;
import com.tripthread.domain.feed.service.FeedService;
import com.tripthread.domain.place.dto.PlaceSummary;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.DayPlaces;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.domain.user.service.UserSummaryService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import com.tripthread.global.storage.FileStorageService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest(FeedCommandController.class)
@Import({
        FeedCommandServiceImpl.class, SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class FeedCommandControllerTest {

    private static final String PATH = "/api/v1/posts";
    private static final String REQUEST = """
            {"content":"본문","placeMode":"SINGLE","placeIds":[12]}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private JwtTokenProvider jwt;
    @MockitoBean private FeedCommandMapper mapper;
    @MockitoBean private FeedService feed;
    @MockitoBean private PlaceService places;
    @MockitoBean private PlanService plans;
    @MockitoBean private TripService trips;
    @MockitoBean private UserService users;
    @MockitoBean private UserSummaryService summaries;
    @MockitoBean private FileStorageService storage;
    @MockitoBean private PlatformTransactionManager transactions;

    @Test
    void allCommandsRequireAuthentication() throws Exception {
        for (var request : List.of(upload(REQUEST, 1), patch(PATH + "/55"), delete(PATH + "/55"),
                post(PATH + "/55/like"), delete(PATH + "/55/like"))) {
            mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        }
        verifyNoInteractions(mapper, storage, users, summaries);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void missingPartAndTooManyImagesUseFeedError(int count) throws Exception {
        mvc.perform(upload(REQUEST, count).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEED_IMAGE_COUNT_INVALID"));
        verifyNoInteractions(storage, mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"placeMode\":\"SINGLE\"}", "{\"placeIds\":[12]}",
            "{\"placeMode\":\"X\",\"placeIds\":[12]}", "{\"placeMode\":1,\"placeIds\":[12]}",
            "{\"placeMode\":\"SINGLE\",\"placeIds\":12}", "{\"placeMode\":\"SINGLE\",\"placeIds\":[\"12\"]}",
            "{\"placeMode\":\"MULTI\",\"placeIds\":[null]}", "{\"placeMode\":\"MULTI\",\"placeIds\":[12.5]}"
    })
    void invalidModeOrIdsUseMappingError(String mapping) throws Exception {
        String json = mapping.replace("{", "{\"content\":\"본문\",").replace(",}", "}");
        mvc.perform(upload(json, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEED_PLACE_MAPPING_REQUIRED"));
        verifyNoInteractions(storage, mapper);
    }

    @Test
    void validatesContentForBothJsonAndMultipart() throws Exception {
        for (String content : List.of("", "  ", "가".repeat(1001), "🌊".repeat(1001))) {
            for (var request : List.of(upload(REQUEST.replace("본문", content), 1),
                    patch(PATH + "/55").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content\":\"" + content + "\"}"))) {
                mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer()))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                        .andExpect(jsonPath("$.errors[0].field").value("content"));
            }
        }
        verifyNoInteractions(mapper, storage);
    }

    @Test
    void distinguishesMissingRequestFromInvalidContent() throws Exception {
        mvc.perform(multipart(PATH).file("images", new byte[]{1}).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        for (String json : List.of("{}", "{\"content\":null}", "{\"content\":123}")) {
            String error = json.contains("123") ? "COMMON_BAD_REQUEST" : "COMMON_INVALID_INPUT";
            for (var request : List.of(upload(json, 1),
                    patch(PATH + "/55").contentType(MediaType.APPLICATION_JSON).content(json))) {
                mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer()))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(error));
            }
        }
        verifyNoInteractions(mapper, storage);
    }

    @Test
    void forwardsMissingPlaceAndFileErrors() throws Exception {
        mvc.perform(upload(REQUEST, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PLACE_NOT_FOUND"));
        verifyNoInteractions(storage);
        when(places.getPlaceSummaries(List.of(12L))).thenReturn(Map.of(12L, mock(PlaceSummary.class)));
        for (var code : List.of(ErrorCode.FILE_EMPTY, ErrorCode.FILE_INVALID_TYPE, ErrorCode.FILE_SIZE_EXCEEDED)) {
            doThrow(new BusinessException(code)).when(storage).storeImage(any(), eq("posts"));
            mvc.perform(upload(REQUEST, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code.name()));
        }
        verifyNoInteractions(mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "false", "[]", "{}", "{\"tripId\":8,\"expectedVersion\":0,\"days\":[]}",
            "{\"tripId\":\"8\",\"expectedVersion\":0,\"days\":[{\"dayNumber\":1,\"placeIds\":[12]}]}",
            "{\"tripId\":8,\"expectedVersion\":-1,\"days\":[{\"dayNumber\":1,\"placeIds\":[12]}]}",
            "{\"tripId\":8,\"days\":[{\"dayNumber\":1,\"placeIds\":[12]}]}",
            "{\"tripId\":8,\"expectedVersion\":0,\"days\":[null]}",
            "{\"tripId\":8,\"expectedVersion\":0,\"days\":[{\"dayNumber\":1.5,\"placeIds\":[12]}]}",
            "{\"tripId\":8,\"expectedVersion\":0,\"days\":[{\"dayNumber\":1,\"placeIds\":[12,12]}]}",
            "{\"tripId\":8,\"expectedVersion\":0,\"days\":[{\"dayNumber\":1,\"placeIds\":[\"12\"]}]}"
    })
    void malformedCourseNeverFallsBackToAnOrdinaryPost(String course) throws Exception {
        String json = REQUEST.replace("}", ",\"course\":" + course + "}");
        mvc.perform(upload(json, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEED_COURSE_INVALID"));
        verifyNoInteractions(mapper, trips, plans, storage);
    }

    @Test
    void selectedCourseKeepsOriginalDayAndCompactsVisitOrder() throws Exception {
        prepareCreate();
        when(trips.lockActiveTrip(8L)).thenReturn(true);
        when(plans.getPlanForPostCourse(8L, 7L, 0L))
                .thenReturn(List.of(new DayPlaces(2, List.of(12L, 99L, 13L))));
        var selected = List.of(new NewCoursePlace(2, 1, 12L), new NewCoursePlace(2, 2, 13L));
        when(mapper.insertCoursePlaces(55L, selected)).thenReturn(2);
        String json = """
                {"content":"본문","placeMode":"SINGLE","placeIds":[12],
                 "course":{"tripId":8,"expectedVersion":0,"days":[{"dayNumber":2,"placeIds":[12,13]}]}}
                """;
        mvc.perform(upload(json, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated());
        verify(mapper).insertCoursePlaces(55L, selected);
    }

    private void prepareCreate() {
        when(places.getPlaceSummaries(List.of(12L))).thenReturn(Map.of(12L, mock(PlaceSummary.class)));
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(storage.storeImage(any(), eq("posts"))).thenReturn("a.jpg");
        when(mapper.insertPost(any())).thenAnswer(call -> {
            call.getArgument(0, NewPost.class).setId(55L);
            return 1;
        });
        when(mapper.insertImages(eq(55L), anyList())).thenReturn(1);
        when(feed.getPost(7, 55)).thenReturn(detail("본문"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void createUsesAuthenticatedAuthorAndReturnsDetailWith201(boolean explicitNull) throws Exception {
        prepareCreate();
        String request = explicitNull ? REQUEST.replace("}", ",\"course\":null}") : REQUEST;
        mvc.perform(upload(request, 1).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.postId").value(55))
                .andExpect(jsonPath("$.data.author.userId").value(7))
                .andExpect(jsonPath("$.data.course").value(nullValue()))
                .andExpect(jsonPath("$.data.mine").value(true));
    }

    @Test
    void ownerCanPatchOnlyContentThenDeleteWithNullData() throws Exception {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.selectPostForUpdate(55)).thenReturn(new LockedPost(7L, false));
        String content = "🌊".repeat(1000);
        when(feed.getPost(7, 55)).thenReturn(detail(content));
        when(mapper.softDeletePost(55)).thenReturn(1);
        mvc.perform(patch(PATH + "/55").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + content + "\",\"placeIds\":[13],\"authorId\":8,\"course\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(content));
        verify(mapper).updateContent(55, content);
        mvc.perform(delete(PATH + "/55").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(nullValue()));
        verifyNoInteractions(storage);
    }

    @Test
    void distinguishesForbiddenFromNotFound() throws Exception {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.selectPostForUpdate(55)).thenReturn(new LockedPost(8L, false));
        mvc.perform(patch(PATH + "/55").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"본문\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEED_FORBIDDEN"));
        mvc.perform(delete(PATH + "/56").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("FEED_POST_NOT_FOUND"));
    }

    @Test
    void likesReturnCurrentStateAndCountForAi() throws Exception {
        when(users.lockAuthAccountById(7)).thenReturn(Optional.of(mock(UserAuthAccount.class)));
        when(mapper.selectPostForUpdate(55)).thenReturn(new LockedPost(null, true));
        when(mapper.countLikes(55)).thenReturn(2L, 1L);
        mvc.perform(post(PATH + "/55/like").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(aMapWithSize(3)))
                .andExpect(jsonPath("$.data.postId").value(55)).andExpect(jsonPath("$.data.liked").value(true))
                .andExpect(jsonPath("$.data.likeCount").value(2));
        mvc.perform(delete(PATH + "/55/like").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.liked").value(false))
                .andExpect(jsonPath("$.data.likeCount").value(1));
        verify(mapper).insertLike(7, 55);
        verify(mapper).deleteLike(7, 55);
    }

    private MockMultipartHttpServletRequestBuilder upload(String json, int count) {
        var request = multipart(PATH).file(new MockMultipartFile(
                "request", "", "application/json", json.getBytes(StandardCharsets.UTF_8)));
        for (int i = 0; i < count; i++) {
            request.file(new MockMultipartFile("images", i + ".jpg", "image/jpeg", new byte[]{1}));
        }
        return request;
    }

    private String bearer() {
        return "Bearer " + jwt.createAccessToken(7L, "me@example.com", UserRole.USER);
    }

    private PostDetailResponse detail(String content) {
        return new PostDetailResponse(55, false, new UserSummary(7L, "나", null), content,
                PostPlaceMode.SINGLE, List.of(), null, 0, false, true, null, null);
    }
}
