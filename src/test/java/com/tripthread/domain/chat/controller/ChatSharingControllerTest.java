package com.tripthread.domain.chat.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.chat.dto.request.ShareMessageRequest;
import com.tripthread.domain.chat.dto.response.ChatMessage;
import com.tripthread.domain.chat.dto.response.ChatMessage.ChatPlace;
import com.tripthread.domain.chat.dto.response.ChatMessage.Registration;
import com.tripthread.domain.chat.dto.response.ChatMessage.SharedPost;
import com.tripthread.domain.chat.service.ChatSharingService;
import com.tripthread.domain.plan.controller.PlanController;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.user.dto.response.UserSummary;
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
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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

@WebMvcTest({ChatSharingController.class, PlanController.class})
@Import({SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class ChatSharingControllerTest {
    private static final String SHARE_URL = "/api/v1/trips/37/messages/share";
    @Autowired private MockMvc mvc;
    @Autowired private JwtTokenProvider tokens;
    @MockitoBean private ChatSharingService service;
    @MockitoBean private PlanService plans;

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"type\":\"\"}", "{\"type\":\"TEXT\",\"placeId\":12}",
            "{\"type\":\"PLACE_SHARE\"}", "{\"type\":\"POST_SHARE\"}",
            "{\"type\":\"PLACE_SHARE\",\"placeId\":0}", "{\"type\":\"POST_SHARE\",\"postId\":-1}",
            "{\"type\":\"PLACE_SHARE\",\"placeId\":12,\"postId\":30}",
            "{\"type\":\"POST_SHARE\",\"placeId\":12}",
            "{\"type\":\"PLACE_SHARE\",\"postId\":30}"
    })
    void mapsBeanValidationFailuresToSharingErrorWithoutCallingService(String body) throws Exception {
        mvc.perform(post(SHARE_URL).header(HttpHeaders.AUTHORIZATION, auth())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("CHAT_SHARE_TARGET_INVALID"));
        verifyNoInteractions(service, plans);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":123,\"placeId\":12}", "{\"type\":\"PLACE_SHARE\",\"placeId\":\"12\"}",
            "{\"type\":\"PLACE_SHARE\",\"placeId\":1.5}",
            "{\"type\":\"PLACE_SHARE\",\"placeId\":9223372036854775808}", "null", "{"
    })
    void malformedJsonKeepsCommonBadRequest(String body) throws Exception {
        mvc.perform(post(SHARE_URL).header(HttpHeaders.AUTHORIZATION, auth())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service, plans);
    }

    @ParameterizedTest
    @MethodSource("validShares")
    void forwardsValidRequestsWithAuthenticatedUserAndReturnsCreatedCard(
            String body, ShareMessageRequest request
    ) throws Exception {
        SharedPost post = request.postId() == null ? null
                : new SharedPost(request.postId(), false, "author", "preview", "https://example.test/post.jpg");
        ChatMessage message = new ChatMessage(105L, 37L, new UserSummary(7L, "sender", null),
                request.type(), null, post, List.of(new ChatPlace(12L, "place", "CAFE",
                "https://example.test/place.jpg", BigDecimal.ONE, BigDecimal.TEN,
                new Registration("UNREGISTERED", null))), OffsetDateTime.parse("2026-12-22T09:00:00+09:00"));
        when(service.share(37L, 7L, request)).thenReturn(message);
        mvc.perform(post(SHARE_URL).header(HttpHeaders.AUTHORIZATION, auth())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.messageId").value(105))
                .andExpect(jsonPath("$.data.type").value(request.type()))
                .andExpect(jsonPath("$.data.places[0].placeId").value(12));
        verify(service).share(37L, 7L, request);
    }

    static Stream<Arguments> validShares() {
        return Stream.of(
                Arguments.of("{\"type\":\"PLACE_SHARE\",\"placeId\":12}",
                        new ShareMessageRequest("PLACE_SHARE", 12L, null)),
                Arguments.of("{\"type\":\"POST_SHARE\",\"postId\":30}",
                        new ShareMessageRequest("POST_SHARE", null, 30L)));
    }

    @Test
    void anotherControllersValidationKeepsCommonInvalidInput() throws Exception {
        mvc.perform(post("/api/v1/trips/37/plan/places").header(HttpHeaders.AUTHORIZATION, auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"placeId\":0,\"dayNumber\":null,\"expectedVersion\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(service, plans);
    }

    @Test
    void authenticationStillRunsBeforeRequestValidation() throws Exception {
        mvc.perform(post(SHARE_URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(service, plans);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRIP_FORBIDDEN", "TRIP_NOT_FOUND", "CHAT_SHARE_TARGET_INVALID"})
    void preservesServiceBusinessErrors(String name) throws Exception {
        ErrorCode code = ErrorCode.valueOf(name);
        ShareMessageRequest request = new ShareMessageRequest("PLACE_SHARE", 12L, null);
        when(service.share(37L, 7L, request)).thenThrow(new BusinessException(code));
        mvc.perform(post(SHARE_URL).header(HttpHeaders.AUTHORIZATION, auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PLACE_SHARE\",\"placeId\":12}"))
                .andExpect(status().is(code.getStatus().value()))
                .andExpect(jsonPath("$.code").value(name));
    }

    private String auth() {
        return "Bearer " + tokens.createAccessToken(7L, "chat@example.test", UserRole.USER);
    }
}