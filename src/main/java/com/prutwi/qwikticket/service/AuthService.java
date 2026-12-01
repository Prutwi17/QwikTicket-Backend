package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.BadRequestException;
import com.prutwi.qwikticket.common.ConflictException;
import com.prutwi.qwikticket.domain.Role;
import com.prutwi.qwikticket.domain.User;
import com.prutwi.qwikticket.dto.AuthDtos.*;
import com.prutwi.qwikticket.repository.UserRepository;
import com.prutwi.qwikticket.security.JwtService;
import com.prutwi.qwikticket.security.UserPrincipal;
import io.jsonwebtoken.Claims;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("An account with that email already exists.");
        }

        Role role = resolveRole(request.role());

        User user = User.builder()
                .fullName(request.fullName().trim())
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .phone(blankToNull(request.phone()))
                .role(role)
                .enabled(true)
                .build();

        userRepository.save(user);
        return issue(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim().toLowerCase())
                .orElseThrow(() -> new BadRequestException("Email or password is incorrect."));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BadRequestException("Email or password is incorrect.");
        }
        if (!user.isEnabled()) {
            throw new BadRequestException("This account has been disabled.");
        }
        return issue(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshRequest request) {
        Claims claims = jwtService.parseAny(request.refreshToken());
        if (!JwtService.TYPE_REFRESH.equals(claims.get("type", String.class))) {
            throw new BadRequestException("That token is not a refresh token.");
        }
        User user = userRepository.findById(Long.valueOf(claims.getSubject()))
                .orElseThrow(() -> new BadRequestException("Account no longer exists."));
        if (!user.isEnabled()) {
            throw new BadRequestException("This account has been disabled.");
        }
        return issue(user);
    }

    @Transactional(readOnly = true)
    public UserDto me(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BadRequestException("Account no longer exists."));
        return toDto(user);
    }

    private AuthResponse issue(User user) {
        String access = jwtService.issueAccessToken(user);
        String refresh = jwtService.issueRefreshToken(user);
        return new AuthResponse(access, refresh, jwtService.accessTtlSeconds(), toDto(user));
    }

    private static UserDto toDto(User user) {
        return new UserDto(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(),
                user.getRole().name());
    }

    /** Self-registration may create a customer or a theatre owner, never an admin. */
    private static Role resolveRole(String raw) {
        if (raw == null || raw.isBlank()) {
            return Role.CUSTOMER;
        }
        try {
            Role role = Role.valueOf(raw.trim().toUpperCase());
            if (role == Role.ADMIN) {
                throw new BadRequestException("Admin accounts cannot be self-registered.");
            }
            return role;
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("role must be CUSTOMER or OWNER.");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public UserPrincipal principalOf(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BadRequestException("Account no longer exists."));
        return UserPrincipal.from(user);
    }
}
