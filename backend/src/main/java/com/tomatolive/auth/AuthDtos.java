package com.tomatolive.auth;

import com.tomatolive.user.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 6, max = 100) String password,
            @NotNull UserRole role,
            @NotBlank @Size(max = 120) String name,
            Double latitude,
            Double longitude,
            @Min(1) @Max(10) Integer riderCapacity
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record AuthResponse(
            String token,
            Long userId,
            Long actorId,
            UserRole role,
            String email,
            String name
    ) {}
}
