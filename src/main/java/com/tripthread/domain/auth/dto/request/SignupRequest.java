package com.tripthread.domain.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotNull @Size(min = 8) String password,
        @NotEmpty String passwordConfirm,
        @NotBlank @Size(max = 50) String nickname,
        @NotBlank @Size(max = 1024) String verificationToken
) {
}
