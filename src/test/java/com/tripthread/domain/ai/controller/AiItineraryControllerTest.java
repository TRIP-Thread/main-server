package com.tripthread.domain.ai.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.ai.dto.request.SaveAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryListResponse;
import com.tripthread.domain.ai.service.AiItineraryManagementService;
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

@WebMvcTest(AiItineraryController.class)
@Import({
        SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class AiItineraryControllerTest {

    private static final String LIST = "/api/v1/trips/10/ai-itineraries";
    private static final String DETAIL = LIST + "/301";
    private static final String SAVE = DETAIL + "/save";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtTokenProvider tokens;
    @MockitoBean
    private AiItineraryManagementService service;

    @Test
    void requiresAuthenticationForAllOperations() throws Exception {
        for (var request : List.of(get(LIST), get(DETAIL), post(SAVE), delete(DETAIL))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(service);
    }

    @Test
    void permitsAbsentBodyAndUsesAuthenticatedUser() throws Exception {
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization())).andExpect(status().isOk());
        verify(service).saveItinerary(10L, 7L, 301L, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"title\":null}", "{\"title\":\"  \"}"})
    void treatsMissingOrBlankTitleAsNoChange(String body) throws Exception {
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(service).saveItinerary(10L, 7L, 301L, new SaveAiItineraryRequest(null));
    }

    @Test
    void validatesUnicodeTitleLengthAndRejectsNumericTitles() throws Exception {
        String title = "🌴".repeat(100);
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":1}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isOk());
        verify(service).saveItinerary(10L, 7L, 301L, new SaveAiItineraryRequest(title));
    }

    @Test
    void exposesConflictDetails() throws Exception {
        when(service.saveItinerary(10L, 7L, 301L, null)).thenThrow(new BusinessException(
                ErrorCode.AI_SAVED_LIMIT_EXCEEDED, Map.of("savedCount", 3, "maxSaveLimit", 3)));
        mvc.perform(post(SAVE).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AI_SAVED_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.details.savedCount").value(3))
                .andExpect(jsonPath("$.details.maxSaveLimit").value(3));
    }

    @Test
    void mapsForbiddenAndNotFound() throws Exception {
        when(service.getSavedItineraries(10L, 7L)).thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        when(service.getItinerary(10L, 7L, 301L)).thenThrow(new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND));
        mvc.perform(get(LIST).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TRIP_FORBIDDEN"));
        mvc.perform(get(DETAIL).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("AI_ITINERARY_NOT_FOUND"));
    }

    @Test
    void returnsEmptyListAndNullDeleteData() throws Exception {
        when(service.getSavedItineraries(10L, 7L)).thenReturn(new AiItineraryListResponse(10L, 0, 3, 2, List.of()));
        mvc.perform(get(LIST).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.maxSaveLimit").value(3));
        mvc.perform(delete(DETAIL).header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(nullValue()));
        verify(service).deleteItinerary(10L, 7L, 301L);
    }

    private String authorization() {
        return "Bearer " + tokens.createAccessToken(7L, "ai@example.test", UserRole.USER);
    }
}
