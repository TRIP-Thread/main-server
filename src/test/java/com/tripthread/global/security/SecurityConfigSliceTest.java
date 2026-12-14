package com.tripthread.global.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.error.GlobalExceptionHandler;
import com.tripthread.global.health.HealthController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = HealthController.class)
@Import({
        SecurityConfig.class,
        JwtTokenProvider.class,
        JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class,
        CustomAccessDeniedHandler.class,
        GlobalExceptionHandler.class,
        SecurityConfigSliceTest.AuthProbeController.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class SecurityConfigSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Test
    @DisplayName("공개 헬스체크 API는 인증 없이 200 OK ApiResponse를 반환한다")
    void publicHealthEndpointReturnsApiResponse() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("존재하지 않는 업로드 리소스는 익명 요청에도 404를 반환한다")
    void missingUploadReturnsNotFound() throws Exception {
        mockMvc.perform(get("/uploads/missing-review-regression.png"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_NOT_FOUND"));
    }

    @Test
    @DisplayName("이메일 중복 확인은 GET 요청만 익명으로 허용한다")
    void emailCheckAllowsOnlyAnonymousGet() throws Exception {
        mockMvc.perform(get("/api/v1/auth/check-email"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/check-email"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("로그인은 POST 요청만 익명으로 허용한다")
    void loginAllowsOnlyAnonymousPost() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("비회원이 보호 API에 접근하면 401 COMMON_UNAUTHORIZED ErrorResponse를 반환한다")
    void protectedEndpointRejectsAnonymousWithErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/posts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("유효하지 않은 JWT로 보호 API 접근 시 401 AUTH_TOKEN_INVALID를 반환한다")
    void invalidJwtReturnsAuthTokenInvalid() throws Exception {
        mockMvc.perform(get("/api/v1/posts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AUTH_TOKEN_INVALID"));
    }

    @Test
    @DisplayName("일반 회원(USER)이 관리자 전용 공지 작성 API 호출 시 403 COMMON_FORBIDDEN을 반환한다")
    void userRoleCannotCreateNotice() throws Exception {
        String userToken = jwtTokenProvider.createAccessToken(10L, "user@example.com", UserRole.USER);

        mockMvc.perform(post("/api/v1/notices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    @DisplayName("소문자 bearer도 유효한 JWT를 인증한다")
    void lowercaseBearerSchemeAuthenticatesValidToken() throws Exception {
        String userToken = jwtTokenProvider.createAccessToken(10L, "user@example.com", UserRole.USER);

        mockMvc.perform(post("/api/v1/notices")
                        .header(HttpHeaders.AUTHORIZATION, "bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }
    @RestController
    static class AuthProbeController {

        @RequestMapping(
                path = {"/api/v1/auth/check-email", "/api/v1/auth/login"},
                method = {RequestMethod.GET, RequestMethod.POST}
        )
        @ResponseStatus(HttpStatus.NO_CONTENT)
        void acceptRequest() {
        }
    }
}
