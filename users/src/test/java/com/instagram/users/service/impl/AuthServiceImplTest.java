package com.instagram.users.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.instagram.common.exception.ConflictException;
import com.instagram.common.exception.UnauthorizedException;
import com.instagram.users.dao.entity.User;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.LoginRequest;
import com.instagram.users.dto.LoginResponse;
import com.instagram.users.dto.RegisterRequest;
import com.instagram.users.dto.RegisterResponse;
import com.instagram.users.service.helpers.JwtTokenService;

class AuthServiceImplTest {

    private final UserRepository users = Mockito.mock(UserRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final JwtTokenService tokens = new JwtTokenService("unit-test-secret-with-at-least-32-bytes!!",
            Duration.ofHours(1), Clock.systemUTC());
    private AuthServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuthServiceImpl(users, encoder, tokens);
    }

    @Test
    void registerHashesThePasswordAndStoresLowercaseValues() {
        RegisterResponse response = service.register(new RegisterRequest("Ann.Smith", "Ann@Example.COM", "secret123"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        User user = saved.getValue();
        assertThat(user.getUsername()).isEqualTo("ann.smith");
        assertThat(user.getEmail()).isEqualTo("ann@example.com");
        assertThat(user.getPasswordHash()).isNotEqualTo("secret123");
        assertThat(encoder.matches("secret123", user.getPasswordHash())).isTrue();
        assertThat(user.getFollowerCount()).isZero();
        assertThat(user.getFollowingCount()).isZero();
        assertThat(user.isCelebrity()).isFalse();
        assertThat(response.userId()).isEqualTo(user.getId());
        assertThat(response.username()).isEqualTo("ann.smith");
    }

    @Test
    void registerDuplicateUsernameIsAConflict() {
        when(users.existsByUsername("ann")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("ann", "new@example.com", "secret123")))
                .isInstanceOf(ConflictException.class).hasMessage("Username already taken");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registerDuplicateEmailIsAConflict() {
        when(users.existsByEmail("ann@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("newann", "ann@example.com", "secret123")))
                .isInstanceOf(ConflictException.class).hasMessage("Email already registered");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registerRaceOnUniqueConstraintIsAConflict() {
        when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("boom",
                new RuntimeException("duplicate key value violates unique constraint \"uq_users_email\"")));

        assertThatThrownBy(() -> service.register(new RegisterRequest("newann", "ann@example.com", "secret123")))
                .isInstanceOf(ConflictException.class).hasMessage("Email already registered");
    }

    @Test
    void loginSuccessReturnsATokenForTheUser() {
        User ann = user("ann", "ann@example.com", "password123");
        when(users.findByEmail("ann@example.com")).thenReturn(Optional.of(ann));

        LoginResponse response = service.login(new LoginRequest("Ann@Example.com", "password123"));

        assertThat(response.expiresIn()).isEqualTo(3600);
        assertThat(tokens.parse(response.accessToken()).userId()).isEqualTo(ann.getId());
    }

    @Test
    void wrongPasswordAndUnknownEmailFailTheSameWay() {
        when(users.findByEmail("ann@example.com"))
                .thenReturn(Optional.of(user("ann", "ann@example.com", "password123")));
        when(users.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        Throwable wrongPassword = catchThrowable(() -> service.login(new LoginRequest("ann@example.com", "nope-nope")));
        Throwable unknownEmail = catchThrowable(() -> service.login(new LoginRequest("ghost@example.com", "password123")));

        assertThat(wrongPassword).isInstanceOf(UnauthorizedException.class);
        assertThat(unknownEmail).isInstanceOf(UnauthorizedException.class).hasMessage(wrongPassword.getMessage());
    }

    private User user(String username, String email, String password) {
        return new User(UUID.randomUUID(), username, email, encoder.encode(password));
    }
}
