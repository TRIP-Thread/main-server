package com.tripthread.domain.trip.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.request.UpdateTripPeriodRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.dto.response.TripDetailResponse;
import com.tripthread.domain.trip.dto.response.TripListItem;
import com.tripthread.domain.trip.dto.response.UpdateTripPeriodResponse;
import com.tripthread.domain.trip.service.TripDetailService;
import com.tripthread.domain.trip.service.TripListService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TripController.class)
@Import({
        SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class TripControllerTest {

    private static final long USER_ID = 7L;
    private static final String TRIPS_URL = "/api/v1/trips";
    private static final String PERIOD_URL = TRIPS_URL + "/{tripId}/period";
    private static final String VALID_BODY = """
            {"title":"  제주 여행  ","startDate":"2026-12-18","endDate":"2026-12-20"}
            """;
    private static final String PERIOD_BODY = """
            {"startDate":"2026-12-18","endDate":"2026-12-19","expectedVersion":4}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private TripService tripService;

    @MockitoBean
    private TripDetailService tripDetailService;

    @MockitoBean
    private TripListService tripListService;

    @Test
    void listsTripsWithDefaultsAndOmitsRegistrationWhenPlaceWasNotRequested() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 18);
        var item = new TripListItem(17L, "제주 여행", date, date, 1, 0, null, 0, null);
        when(tripListService.findTrips(USER_ID, 0, 20, null)).thenReturn(PageResponse.of(List.of(item), 0, 20, 1));

        mockMvc.perform(get(TRIPS_URL).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].tripId").value(17))
                .andExpect(jsonPath("$.data.items[0].lastMessage").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].selectedPlaceRegistration").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20));
    }

    @Test
    void rejectsMalformedListQueryBeforeCallingService() throws Exception {
        mockMvc.perform(get(TRIPS_URL).param("placeId", "text").header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(tripListService);
    }

    @Test
    void requiresAuthenticationForTripList() throws Exception {
        mockMvc.perform(get(TRIPS_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(tripListService);
    }

    @Test
    void updatesTripPeriodAsAuthenticatedMember() throws Exception {
        LocalDate startDate = LocalDate.of(2026, 12, 18);
        LocalDate endDate = startDate.plusDays(1);
        var request = new UpdateTripPeriodRequest(startDate, endDate, 4L);
        when(tripService.updateTripPeriod(17L, USER_ID, request))
                .thenReturn(new UpdateTripPeriodResponse(17L, startDate, endDate, 2, 5));

        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(PERIOD_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(17))
                .andExpect(jsonPath("$.data.startDate").value("2026-12-18"))
                .andExpect(jsonPath("$.data.endDate").value("2026-12-19"))
                .andExpect(jsonPath("$.data.totalDays").value(2))
                .andExpect(jsonPath("$.data.planningVersion").value(5));
    }

    @Test
    void returnsCurrentVersionOnPeriodConflict() throws Exception {
        var request = new UpdateTripPeriodRequest(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 19), 4L);
        when(tripService.updateTripPeriod(17L, USER_ID, request))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT, Map.of("currentVersion", 5L)));

        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(PERIOD_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.details.currentVersion").value(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"4\"", "4.5", "9223372036854775808"})
    void rejectsWrongPeriodVersionType(String version) throws Exception {
        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERIOD_BODY.replace("\"expectedVersion\":4", "\"expectedVersion\":" + version)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(tripService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30", "0000-02-29"})
    void rejectsInvalidPeriodDate(String endDate) throws Exception {
        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERIOD_BODY.replace("2026-12-19", endDate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(tripService);
    }

    @Test
    void rejectsMissingOrNegativePeriodVersion() throws Exception {
        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERIOD_BODY.replace(",\"expectedVersion\":4", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        mockMvc.perform(patch(PERIOD_URL, 17L).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERIOD_BODY.replace("\"expectedVersion\":4", "\"expectedVersion\":-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(tripService);
    }

    @Test
    void returnsCreatedUsingAuthenticatedUserAndTrimmedTitle() throws Exception {
        LocalDate startDate = LocalDate.of(2026, 12, 18);
        LocalDate endDate = LocalDate.of(2026, 12, 20);
        when(tripService.createTrip(USER_ID, new CreateTripRequest("제주 여행", startDate, endDate)))
                .thenReturn(new CreateTripResponse(17L, "제주 여행", startDate, endDate, 3, 1, 0));

        mockMvc.perform(post(TRIPS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.tripId").value(17))
                .andExpect(jsonPath("$.data.startDate").value("2026-12-18"))
                .andExpect(jsonPath("$.data.totalDays").value(3))
                .andExpect(jsonPath("$.data.memberCount").value(1))
                .andExpect(jsonPath("$.data.planningVersion").value(0));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(post(TRIPS_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(tripService);
    }

    @Test
    void returnsTripDetailUsingTheAuthenticatedUser() throws Exception {
        LocalDate startDate = LocalDate.of(2026, 12, 18);
        when(tripDetailService.getTripDetail(17L, USER_ID)).thenReturn(new TripDetailResponse(
                17L, "제주 여행", startDate, startDate.plusDays(2), 3, 1, 4,
                List.of(new TripDetailResponse.Member(
                        USER_ID, "여행자", null, OffsetDateTime.parse("2026-12-17T11:30:05.123+09:00")
                )),
                List.of()
        ));

        mockMvc.perform(get(TRIPS_URL + "/{tripId}", 17L).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tripId").value(17))
                .andExpect(jsonPath("$.data.totalDays").value(3))
                .andExpect(jsonPath("$.data.planningVersion").value(4))
                .andExpect(jsonPath("$.data.members[0].userId").value(7))
                .andExpect(jsonPath("$.data.members[0].joinedAt").value("2026-12-17T11:30:05.123+09:00"))
                .andExpect(jsonPath("$.data.pendingInvitations").isArray())
                .andExpect(jsonPath("$.data.pendingInvitations").isEmpty());
    }

    @Test
    void requiresAuthenticationForTripDetail() throws Exception {
        mockMvc.perform(get(TRIPS_URL + "/{tripId}", 17L))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(tripDetailService);
    }

    @ParameterizedTest
    @CsvSource({"TRIP_FORBIDDEN,403", "TRIP_NOT_FOUND,404"})
    void mapsTripDetailAccessErrors(ErrorCode errorCode, int expectedStatus) throws Exception {
        when(tripDetailService.getTripDetail(17L, USER_ID)).thenThrow(new BusinessException(errorCode));

        mockMvc.perform(get(TRIPS_URL + "/{tripId}", 17L).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").value(errorCode.name()));
    }

    @Test
    void leavesTripAsAuthenticatedUserAndReturnsNullData() throws Exception {
        mockMvc.perform(delete(TRIPS_URL + "/{tripId}/members/me", 17L)
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(nullValue()));

        verify(tripService).leaveTrip(17L, USER_ID);
    }

    @Test
    void rejectsBlankTitle() throws Exception {
        mockMvc.perform(post(TRIPS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("제주 여행", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(tripService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"2026-02-30\"", "\"0000-02-29\"", "[2026,12,18]"})
    void rejectsInvalidCalendarDate(String startDate) throws Exception {
        mockMvc.perform(post(TRIPS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"2026-12-18\"", startDate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(tripService);
    }

    @Test
    void rejectsNumericTitle() throws Exception {
        mockMvc.perform(post(TRIPS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"  제주 여행  \"", "123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(tripService);
    }

    private String authorization() {
        return "Bearer " + jwtTokenProvider.createAccessToken(USER_ID, "traveler@example.com", UserRole.USER);
    }
}
