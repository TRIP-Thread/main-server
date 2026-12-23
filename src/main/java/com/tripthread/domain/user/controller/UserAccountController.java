package com.tripthread.domain.user.controller;

import com.tripthread.domain.user.dto.request.UpdateNicknameRequest;
import com.tripthread.domain.user.dto.request.WithdrawRequest;
import com.tripthread.domain.user.dto.response.NicknameResponse;
import com.tripthread.domain.user.dto.response.ProfileImageResponse;
import com.tripthread.domain.user.service.UserAccountService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import com.tripthread.global.security.JwtProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users/me")
@Tag(name = "사용자")
public class UserAccountController {

    private static final String REFRESH_COOKIE = "refreshToken";
    private static final String AUTH_COOKIE_PATH = "/api/v1/auth";

    private final UserAccountService accountService;
    private final JwtProperties jwtProperties;

    @PatchMapping("/nickname")
    @Operation(summary = "본인 닉네임 수정", description = "탈퇴 회원의 닉네임도 재사용할 수 없습니다.")
    public ApiResponse<NicknameResponse> updateNickname(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody UpdateNicknameRequest request
    ) {
        return ApiResponse.ok(accountService.updateNickname(principal.userId(), request.nickname()));
    }

    @PatchMapping(value = "/profile-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "본인 프로필 사진 변경", description = "5MB 이하의 jpg, jpeg, png, webp 파일 한 장을 업로드합니다.")
    public ApiResponse<ProfileImageResponse> updateProfileImage(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestPart("image") MultipartFile image,
            MultipartHttpServletRequest request
    ) {
        if (request.getMultiFileMap().size() != 1 || request.getFiles("image").size() != 1) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        return ApiResponse.ok(accountService.updateProfileImage(principal.userId(), image));
    }

    @DeleteMapping("/profile-image")
    @Operation(summary = "본인 프로필 사진 삭제", description = "기본 이미지로 복귀합니다.")
    public ApiResponse<ProfileImageResponse> deleteProfileImage(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(accountService.deleteProfileImage(principal.userId()));
    }

    @PostMapping("/withdraw")
    @Operation(summary = "회원 탈퇴", description = "현재 비밀번호를 확인하고 모든 세션의 Refresh Token을 무효화합니다.")
    public ResponseEntity<ApiResponse<Void>> withdraw(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody WithdrawRequest request
    ) {
        accountService.withdraw(principal.userId(), request.currentPassword());
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(jwtProperties.cookieSecure())
                .sameSite(jwtProperties.cookieSameSite())
                .path(AUTH_COOKIE_PATH)
                .maxAge(0)
                .build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(ApiResponse.ok());
    }
}
