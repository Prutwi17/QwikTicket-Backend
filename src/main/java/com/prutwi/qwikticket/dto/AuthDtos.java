package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request/response shapes for the auth endpoints, grouped by feature. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank(message = "Name is required") @Size(max = 120) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Enter a valid email") String email,
            @NotBlank(message = "Password is required") @Size(min = 8, max = 72,
                    message = "Password must be at least 8 characters") String password,
            @Size(max = 20) String phone,
            /** CUSTOMER or OWNER only — ADMIN is never granted through self-registration. */
            String role) {
    }

    public record LoginRequest(
            @NotBlank(message = "Email is required") @Email String email,
            @NotBlank(message = "Password is required") String password) {
    }

    public record RefreshRequest(
            @NotBlank(message = "Refresh token is required") String refreshToken) {
    }

    public record AuthResponse(String accessToken, String refreshToken, long expiresIn, UserDto user) {
    }

    public record UserDto(Long id, String fullName, String email, String phone, String role) {
    }
}
