package com.tripthread.domain.auth.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtTokenProvider;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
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
    private static final String EMAIL_VERIFICATIONS = "/api/v1/auth/email-verifications";
    private static final String VERIFY_EMAIL = EMAIL_VERIFICATIONS + "/verify";
    private static final String EMAIL = "traveler@example.com";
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

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void anonymouslySendsAnEmailVerificationForEitherPurpose(EmailVerificationPurpose purpose) throws Exception {
        when(authService.sendEmailVerification(EMAIL, purpose))
                .thenReturn(new SendEmailVerificationResponse(EMAIL, purpose, 300, 60));

        mockMvc.perform(post(EMAIL_VERIFICATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","purpose":"%s"}
                                """.formatted(EMAIL, purpose)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value(EMAIL))
                .andExpect(jsonPath("$.data.purpose").value(purpose.name()))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.data.cooldownSeconds").value(60));
    }

    @ParameterizedTest
    @EnumSource(EmailVerificationPurpose.class)
    void anonymouslyVerifiesACodeWithALeadingZero(EmailVerificationPurpose purpose) throws Exception {
        when(authService.verifyEmailVerification(EMAIL, purpose, "012345"))
                .thenReturn(new VerifyEmailVerificationResponse(EMAIL, purpose, true));

        mockMvc.perform(post(VERIFY_EMAIL).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","purpose":"%s","code":"012345"}
                                """.formatted(EMAIL, purpose)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value(EMAIL))
                .andExpect(jsonPath("$.data.purpose").value(purpose.name()))
                .andExpect(jsonPath("$.data.verified").value(true));
    }

    @ParameterizedTest
    @CsvSource({
            EMAIL_VERIFICATIONS + ",email",
            EMAIL_VERIFICATIONS + ",purpose",
            VERIFY_EMAIL + ",email",
            VERIFY_EMAIL + ",purpose",
            VERIFY_EMAIL + ",code"
    })
    void rejectsInvalidEmailVerificationFields(String path, String field) throws Exception {
        String email = field.equals("email") ? "not-an-email" : EMAIL;
        String purpose = field.equals("purpose") ? "LOGIN" : "SIGNUP";
        String body = path.equals(VERIFY_EMAIL)
                ? """
                        {"email":"%s","purpose":"%s","code":"%s"}
                        """.formatted(email, purpose, field.equals("code") ? "0012a3" : "012345")
                : """
                        {"email":"%s","purpose":"%s"}
                        """.formatted(email, purpose);

        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(authService);
    }

    @Test
    void returnsCooldownDetails() throws Exception {
        when(authService.sendEmailVerification(EMAIL, EmailVerificationPurpose.SIGNUP))
                .thenThrow(new BusinessException(ErrorCode.AUTH_EMAIL_COOLDOWN, Map.of("retryAfterSeconds", 42)));

        mockMvc.perform(post(EMAIL_VERIFICATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","purpose":"SIGNUP"}
                                """.formatted(EMAIL)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AUTH_EMAIL_COOLDOWN"))
                .andExpect(jsonPath("$.details.retryAfterSeconds").value(42));
    }

    @ParameterizedTest
    @CsvSource({
            "SIGNUP,AUTH_EMAIL_ALREADY_EXISTS,409",
            "PASSWORD_RESET,USER_NOT_FOUND,404",
            "PASSWORD_RESET,AUTH_WITHDRAWN_USER,401",
            "SIGNUP,AUTH_EMAIL_SEND_FAILED,502"
    })
    void mapsSendErrors(EmailVerificationPurpose purpose, ErrorCode error, int httpStatus) throws Exception {
        when(authService.sendEmailVerification(EMAIL, purpose)).thenThrow(new BusinessException(error));

        mockMvc.perform(post(EMAIL_VERIFICATIONS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","purpose":"%s"}
                                """.formatted(EMAIL, purpose)))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(error.name()));
    }

    @ParameterizedTest
    @CsvSource({
            "AUTH_EMAIL_CODE_ALREADY_USED,400",
            "AUTH_EMAIL_CODE_EXPIRED,400",
            "AUTH_EMAIL_CODE_INVALID,400",
            "AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED,429"
    })
    void mapsVerificationErrors(ErrorCode error, int httpStatus) throws Exception {
        when(authService.verifyEmailVerification(EMAIL, EmailVerificationPurpose.SIGNUP, "012345"))
                .thenThrow(new BusinessException(error));

        mockMvc.perform(post(VERIFY_EMAIL).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","purpose":"SIGNUP","code":"012345"}
                                """.formatted(EMAIL)))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(error.name()));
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
