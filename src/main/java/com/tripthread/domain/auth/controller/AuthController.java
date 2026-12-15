package com.tripthread.domain.auth.controller;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripthread.domain.auth.dto.request.CheckEmailRequest;
import com.tripthread.domain.auth.dto.request.CheckNicknameRequest;
import com.tripthread.domain.auth.dto.response.CheckEmailResponse;
import com.tripthread.domain.auth.dto.response.CheckNicknameResponse;
import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.global.response.ApiResponse;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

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
}
