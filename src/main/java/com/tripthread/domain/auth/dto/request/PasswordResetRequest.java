package com.tripthread.domain.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotNull @Size(min = 8) String newPassword,
        @NotEmpty String newPasswordConfirm,
        @NotBlank @Size(max = 1024) String verificationToken
) {
}
