package com.proofr.founderreach.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}

    public record SignupRequest(@NotBlank(message = "Enter your full name.") @Size(max = 160) String fullName,
                                @NotBlank(message = "Enter your email address.")
                                        @Email(message = "Enter a valid email address.") @Size(max = 320) String email,
                                @NotBlank @Size(min = 8, max = 128) String password,
                                @NotBlank @Size(min = 8, max = 128) String confirmPassword) {}

    public record LoginRequest(@NotBlank(message = "Enter your email address.")
                                       @Email(message = "Enter a valid email address.") @Size(max = 320) String email,
                               @NotBlank @Size(max = 128) String password) {}

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 320) String email) {}

    public record ResetPasswordRequest(@NotBlank @Size(min = 32, max = 512) String token,
                                       @NotBlank @Size(min = 8, max = 128) String password,
                                       @NotBlank @Size(min = 8, max = 128) String confirmPassword) {}

    public record AuthUser(UUID id, String fullName, String email) {}
}
