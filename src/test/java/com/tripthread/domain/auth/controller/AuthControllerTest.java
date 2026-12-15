package com.tripthread.domain.auth.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(AuthController.class)
@Import({
        SecurityConfig.class,
        JwtTokenProvider.class,
        JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class,
        CustomAccessDeniedHandler.class
})
@ActiveProfiles("test")
class AuthControllerTest {

    private static final String CHECK_EMAIL = "/api/v1/auth/check-email";
    private static final String CHECK_NICKNAME = "/api/v1/auth/check-nickname";
    private static final String EMAIL_AT_LIMIT = "a".repeat(64) + "@"
            + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";
    private static final String NICKNAME_AT_LIMIT = "제주 ".repeat(16) + "여행";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anonymousEmailCheckReturnsAvailability(boolean available) throws Exception {
        when(authService.isEmailAvailable(EMAIL_AT_LIMIT)).thenReturn(available);

        mockMvc.perform(get(CHECK_EMAIL).queryParam("email", EMAIL_AT_LIMIT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value(EMAIL_AT_LIMIT))
                .andExpect(jsonPath("$.data.available").value(available))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anonymousNicknameCheckAllowsInternalSpacesAndReturnsAvailability(boolean available) throws Exception {
        when(authService.isNicknameAvailable(NICKNAME_AT_LIMIT)).thenReturn(available);

        mockMvc.perform(get(CHECK_NICKNAME).queryParam("nickname", NICKNAME_AT_LIMIT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.nickname").value(NICKNAME_AT_LIMIT))
                .andExpect(jsonPath("$.data.available").value(available))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "traveler.example.com", "traveler@"})
    void rejectsMissingBlankOrMalformedEmail(String email) throws Exception {
        expectInvalidInput(CHECK_EMAIL, "email", email);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void rejectsMissingOrBlankNickname(String nickname) throws Exception {
        expectInvalidInput(CHECK_NICKNAME, "nickname", nickname);
    }

    @Test
    void rejectsEmailOverTheColumnLimit() throws Exception {
        expectInvalidInput(CHECK_EMAIL, "email", EMAIL_AT_LIMIT + "m");
    }

    @Test
    void rejectsNicknameOverTheColumnLimit() throws Exception {
        expectInvalidInput(CHECK_NICKNAME, "nickname", NICKNAME_AT_LIMIT + "자");
    }

    @ParameterizedTest
    @ValueSource(strings = {CHECK_EMAIL, CHECK_NICKNAME})
    void anonymousPostIsUnauthorized(String path) throws Exception {
        mockMvc.perform(post(path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(authService);
    }

    private void expectInvalidInput(String path, String field, String value) throws Exception {
        MockHttpServletRequestBuilder request = get(path);
        if (value != null) {
            request.queryParam(field, value);
        }

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(authService);
    }
}
