package com.tripthread.domain.trip.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
    private static final String VALID_BODY = """
            {"title":"  제주 여행  ","startDate":"2026-12-18","endDate":"2026-12-20"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private TripService tripService;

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
    @ValueSource(strings = {"\"2026-02-30\"", "[2026,12,18]"})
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
