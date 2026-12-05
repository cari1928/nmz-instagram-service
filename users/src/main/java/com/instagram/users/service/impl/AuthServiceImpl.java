package com.instagram.users.service.impl;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.instagram.common.exception.ConflictException;
import com.instagram.common.exception.UnauthorizedException;
import com.instagram.users.dao.entity.User;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.LoginRequest;
import com.instagram.users.dto.LoginResponse;
import com.instagram.users.dto.RegisterRequest;
import com.instagram.users.dto.RegisterResponse;
import com.instagram.users.service.AuthService;
import com.instagram.users.service.helpers.JwtTokenService;

@Service
public class AuthServiceImpl implements AuthService {

    private static final String INVALID_CREDENTIALS = "Invalid email or password";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService tokens;

    public AuthServiceImpl(UserRepository users, PasswordEncoder passwordEncoder, JwtTokenService tokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
    }

    @Override
    public RegisterResponse register(RegisterRequest request) {
        if (users.existsByUsername(request.username())) {
            throw new ConflictException("Username already taken");
        }
        if (users.existsByEmail(request.email())) {
            throw new ConflictException("Email already registered");
        }
        User user = new User(UUID.randomUUID(), request.username(), request.email(),
                passwordEncoder.encode(request.password()));
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // lost a race with a concurrent registration: the unique constraints are the source of truth
            throw new ConflictException(conflictMessage(e));
        }
        return new RegisterResponse(user.getId(), user.getUsername());
    }

    @Override
    public LoginResponse login(LoginRequest request) {
        User user = users.findByEmail(request.email())
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> new UnauthorizedException(INVALID_CREDENTIALS));
        return new LoginResponse(tokens.issue(user.getId(), user.getUsername()), tokens.ttlSeconds());
    }

    private static String conflictMessage(DataIntegrityViolationException e) {
        String message = String.valueOf(e.getMostSpecificCause().getMessage());
        return message.contains("uq_users_email") ? "Email already registered" : "Username already taken";
    }
}
