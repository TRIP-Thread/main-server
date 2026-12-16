package com.tripthread.domain.auth.controller;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripthread.domain.auth.dto.AuthSession;
import com.tripthread.domain.auth.dto.request.CheckEmailRequest;
import com.tripthread.domain.auth.dto.request.CheckNicknameRequest;
import com.tripthread.domain.auth.dto.request.LoginRequest;
import com.tripthread.domain.auth.dto.request.PasswordResetRequest;
import com.tripthread.domain.auth.dto.request.SendEmailVerificationRequest;
import com.tripthread.domain.auth.dto.request.SignupRequest;
import com.tripthread.domain.auth.dto.request.VerifyEmailVerificationRequest;
import com.tripthread.domain.auth.dto.response.CheckEmailResponse;
import com.tripthread.domain.auth.dto.response.CheckNicknameResponse;
import com.tripthread.domain.auth.dto.response.LoginResponse;
import com.tripthread.domain.auth.dto.response.ReissueResponse;
import com.tripthread.domain.auth.dto.response.SendEmailVerificationResponse;
import com.tripthread.domain.auth.dto.response.SignupResponse;
import com.tripthread.domain.auth.dto.response.VerifyEmailVerificationResponse;
import com.tripthread.domain.auth.enums.EmailVerificationPurpose;
import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import com.tripthread.global.security.JwtProperties;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final String REFRESH_COOKIE = "refreshToken";
    private static final String AUTH_COOKIE_PATH = "/api/v1/auth";
    private static final String TOKEN_TYPE = "Bearer";

    private final AuthService authService;
    private final JwtProperties jwtProperties;

    @GetMapping("/check-email")
    @SecurityRequirements
    public ApiResponse<CheckEmailResponse> checkEmail(
            @ParameterObject @Valid @ModelAttribute CheckEmailRequest request
    ) {
        String email = request.email();
        return ApiResponse.ok(new CheckEmailResponse(email, authService.isEmailAvailable(email)));
    }

    @GetMapping("/check-nickname")
    @SecurityRequirements
    public ApiResponse<CheckNicknameResponse> checkNickname(
            @ParameterObject @Valid @ModelAttribute CheckNicknameRequest request
    ) {
        String nickname = request.nickname();
        return ApiResponse.ok(new CheckNicknameResponse(nickname, authService.isNicknameAvailable(nickname)));
    }

    @PostMapping("/email-verifications")
    @SecurityRequirements
    public ApiResponse<SendEmailVerificationResponse> sendEmailVerification(
            @Valid @RequestBody SendEmailVerificationRequest request
    ) {
        return ApiResponse.ok(authService.sendEmailVerification(
                request.email(), EmailVerificationPurpose.valueOf(request.purpose())));
    }

    @PostMapping("/email-verifications/verify")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<VerifyEmailVerificationResponse>> verifyEmailVerification(
            @Valid @RequestBody VerifyEmailVerificationRequest request
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(authService.verifyEmailVerification(
                        request.email(), EmailVerificationPurpose.valueOf(request.purpose()), request.code())));
    }

    @PostMapping("/signup")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<SignupResponse>> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(authService.signup(request)));
    }

    @PostMapping("/login")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {
        var session = authService.login(request);
        var response = new LoginResponse(session.accessToken(), TOKEN_TYPE, session.expiresInSeconds(), session.user());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie(session.refreshToken(), jwtProperties.refreshExpirationSeconds()))
                .body(ApiResponse.ok(response));
    }

    @PostMapping("/reissue")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<ReissueResponse>> reissue(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
            HttpServletResponse servletResponse
    ) {
        AuthSession session;
        try {
            session = authService.reissue(refreshToken);
        } catch (BusinessException ex) {
            if (ex.getErrorCode().getStatus() == HttpStatus.UNAUTHORIZED) {
                servletResponse.addHeader(HttpHeaders.SET_COOKIE, refreshCookie("", 0));
            }
            throw ex;
        }
        var response = new ReissueResponse(session.accessToken(), TOKEN_TYPE, session.expiresInSeconds());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie(session.refreshToken(), jwtProperties.refreshExpirationSeconds()))
                .body(ApiResponse.ok(response));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal AuthPrincipal principal,
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        authService.logout(principal.userId(), refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", 0))
                .body(ApiResponse.ok());
    }

    @PostMapping("/password-reset")
    @SecurityRequirements
    public ApiResponse<Void> resetPassword(@Valid @RequestBody PasswordResetRequest request) {
        authService.resetPassword(request);
        return ApiResponse.ok();
    }

    private String refreshCookie(String token, long maxAgeSeconds) {
        return ResponseCookie.from(REFRESH_COOKIE, token)
                .httpOnly(true)
                .secure(jwtProperties.cookieSecure())
                .sameSite(jwtProperties.cookieSameSite())
                .path(AUTH_COOKIE_PATH)
                .maxAge(maxAgeSeconds)
                .build().toString();
    }
}
