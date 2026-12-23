package com.tripthread.domain.plan.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.plan.dto.request.ApplyAiItineraryRequest;
import com.tripthread.domain.plan.dto.request.MovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.RemovePlanPlaceRequest;
import com.tripthread.domain.plan.dto.request.ReorderPlanDayRequest;
import com.tripthread.domain.plan.dto.response.DayRouteResponse;
import com.tripthread.domain.plan.dto.response.PlanPlaceChangeResponse;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.dto.response.ReorderPlanDayResponse;
import com.tripthread.domain.plan.service.DayRouteService;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

@WebMvcTest({PlanController.class, DayRouteController.class})
@Import({
        SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class PlanControllerTest {

    private static final String MOVE_URL = "/api/v1/trips/29/plan/places/12";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtTokenProvider tokens;
    @MockitoBean
    private PlanService service;
    @MockitoBean
    private DayRouteService dayRouteService;

    @Test
    void readsDrivingRouteWithCurrentUserAndVersion() throws Exception {
        var path = List.of(new DayRouteResponse.Point(33, 126), new DayRouteResponse.Point(33.1, 126.1));
        var leg = new DayRouteResponse.Leg(3L, 4L, 100, 30, path);
        when(dayRouteService.getDayRoute(29L, 7L, 2, 0))
                .thenReturn(new DayRouteResponse(0, 2, 100, 30, List.of(leg)));
        mockMvc.perform(get("/api/v1/trips/29/plan/days/2/route").param("expectedVersion", "0")
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planningVersion").value(0))
                .andExpect(jsonPath("$.data.legs[0].toPlaceId").value(4))
                .andExpect(jsonPath("$.data.legs[0].path[1].latitude").value(33.1));
    }

    @Test
    void requiresRouteAuthenticationAndVersion() throws Exception {
        String path = "/api/v1/trips/29/plan/days/2/route";
        mockMvc.perform(get(path).param("expectedVersion", "0")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(dayRouteService);
    }

    @Test
    void acceptsExplicitNullDayAndReturnsCandidateState() throws Exception {
        when(service.movePlace(29L, 7L, 12L, new MovePlanPlaceRequest(null, 4L)))
                .thenReturn(new PlanPlaceChangeResponse(
                        12L, PlanPlaceChangeResponse.Status.CANDIDATE, null, null, 5));

        mockMvc.perform(patch(MOVE_URL).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dayNumber\":null,\"expectedVersion\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANDIDATE"))
                .andExpect(jsonPath("$.data.dayNumber").value(nullValue()))
                .andExpect(jsonPath("$.data.visitOrder").value(nullValue()))
                .andExpect(jsonPath("$.data.planningVersion").value(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"expectedVersion\":4}",
            "{\"dayNumber\":\"2\",\"expectedVersion\":4}",
            "{\"dayNumber\":1.5,\"expectedVersion\":4}",
            "{\"dayNumber\":9223372036854775808,\"expectedVersion\":4}",
            "{\"dayNumber\":null,\"expectedVersion\":\"4\"}",
            "{\"dayNumber\":null,\"expectedVersion\":4.5}"
    })
    void rejectsMissingDayAndNonIntegerTypes(String body) throws Exception {
        mockMvc.perform(patch(MOVE_URL).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"dayNumber\":null}", "{\"dayNumber\":null,\"expectedVersion\":null}",
            "{\"dayNumber\":null,\"expectedVersion\":-1}"
    })
    void requiresNonnegativeVersion(String body) throws Exception {
        mockMvc.perform(patch(MOVE_URL).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(patch(MOVE_URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dayNumber\":2,\"expectedVersion\":4}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void returnsCurrentVersionOnConflict() throws Exception {
        when(service.movePlace(29L, 7L, 12L, new MovePlanPlaceRequest(2L, 4L)))
                .thenThrow(new BusinessException(ErrorCode.PLAN_VERSION_CONFLICT, Map.of("currentVersion", 5L)));
        mockMvc.perform(patch(MOVE_URL).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dayNumber\":2,\"expectedVersion\":4}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.details.currentVersion").value(5));
    }

    @Test
    void removesCandidateWith200AndUnregisteredState() throws Exception {
        when(service.removePlace(29L, 7L, 12L, new RemovePlanPlaceRequest(4L)))
                .thenReturn(new PlanPlaceChangeResponse(
                        12L, PlanPlaceChangeResponse.Status.UNREGISTERED, null, null, 5));
        mockMvc.perform(post(MOVE_URL + "/remove").header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UNREGISTERED"))
                .andExpect(jsonPath("$.data.dayNumber").value(nullValue()))
                .andExpect(jsonPath("$.data.visitOrder").value(nullValue()))
                .andExpect(jsonPath("$.data.planningVersion").value(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"expectedVersion\":null}", "{\"expectedVersion\":-1}"})
    void removalRequiresNonnegativeVersion(String body) throws Exception {
        mockMvc.perform(post(MOVE_URL + "/remove").header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"4\"", "4.5", "true", "9223372036854775808"})
    void removalRejectsNonIntegerVersion(String version) throws Exception {
        mockMvc.perform(post(MOVE_URL + "/remove").header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":" + version + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void returnsTheRequestedOrderAndNewVersion() throws Exception {
        var ids = List.of(18L, 12L);
        when(service.reorderDay(29L, 7L, 2L, new ReorderPlanDayRequest(ids, 4L)))
                .thenReturn(new ReorderPlanDayResponse(2, ids, 5));
        mockMvc.perform(patch("/api/v1/trips/29/plan/days/2/order")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"placeIds\":[18,12],\"expectedVersion\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dayNumber").value(2))
                .andExpect(jsonPath("$.data.placeIds[0]").value(18))
                .andExpect(jsonPath("$.data.placeIds[1]").value(12))
                .andExpect(jsonPath("$.data.planningVersion").value(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"expectedVersion\":4}", "{\"placeIds\":null,\"expectedVersion\":4}",
            "{\"placeIds\":[null],\"expectedVersion\":4}", "{\"placeIds\":[0],\"expectedVersion\":4}",
            "{\"placeIds\":[-1],\"expectedVersion\":4}", "{\"placeIds\":[12]}",
            "{\"placeIds\":[],\"expectedVersion\":-1}", "{\"placeIds\":[],\"expectedVersion\":null}"
    })
    void validatesOrderFieldsAndEachPlaceId(String body) throws Exception {
        mockMvc.perform(patch("/api/v1/trips/29/plan/days/2/order")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"placeIds\":\"12\",\"expectedVersion\":4}", "{\"placeIds\":[\"12\"],\"expectedVersion\":4}",
            "{\"placeIds\":[1.5],\"expectedVersion\":4}", "{\"placeIds\":[true],\"expectedVersion\":4}",
            "{\"placeIds\":[9223372036854775808],\"expectedVersion\":4}",
            "{\"placeIds\":[],\"expectedVersion\":\"4\"}", "{\"placeIds\":[],\"expectedVersion\":4.5}"
    })
    void rejectsMalformedOrderTypes(String body) throws Exception {
        mockMvc.perform(patch("/api/v1/trips/29/plan/days/2/order")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void appliesAiWithAuthenticatedUserAndReturnsFullPlan() throws Exception {
        LocalDate start = LocalDate.of(2026, 12, 22);
        when(service.applyAiItinerary(29L, 7L, new ApplyAiItineraryRequest(301L, 4L)))
                .thenReturn(new PlanResponse(29L, start, start, 1, 5, List.of(),
                        List.of(new PlanResponse.Day(1, start, List.of()))));
        mockMvc.perform(post("/api/v1/trips/29/plan/apply-ai")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aiItineraryId\":301,\"expectedVersion\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(29))
                .andExpect(jsonPath("$.data.planningVersion").value(5))
                .andExpect(jsonPath("$.data.days[0].dayNumber").value(1))
                .andExpect(jsonPath("$.data.candidates").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"expectedVersion\":0}", "{\"aiItineraryId\":301}",
            "{\"aiItineraryId\":null,\"expectedVersion\":0}",
            "{\"aiItineraryId\":0,\"expectedVersion\":0}",
            "{\"aiItineraryId\":-1,\"expectedVersion\":0}",
            "{\"aiItineraryId\":301,\"expectedVersion\":null}",
            "{\"aiItineraryId\":301,\"expectedVersion\":-1}"
    })
    void validatesAiApplicationFields(String body) throws Exception {
        mockMvc.perform(post("/api/v1/trips/29/plan/apply-ai")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"aiItineraryId\":\"301\",\"expectedVersion\":0}",
            "{\"aiItineraryId\":1.5,\"expectedVersion\":0}",
            "{\"aiItineraryId\":true,\"expectedVersion\":0}",
            "{\"aiItineraryId\":9223372036854775808,\"expectedVersion\":0}",
            "{\"aiItineraryId\":301,\"expectedVersion\":\"0\"}",
            "{\"aiItineraryId\":301,\"expectedVersion\":0.5}",
            "{\"aiItineraryId\":301,\"expectedVersion\":false}",
            "{\"aiItineraryId\":301,\"expectedVersion\":9223372036854775808}", "null", "{"
    })
    void rejectsMalformedAiApplicationJson(String body) throws Exception {
        mockMvc.perform(post("/api/v1/trips/29/plan/apply-ai")
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void aiApplicationRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/trips/29/plan/apply-ai")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aiItineraryId\":301,\"expectedVersion\":0}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    private String authorization() {
        return "Bearer " + tokens.createAccessToken(7L, "plan@example.test", UserRole.USER);
    }
}
