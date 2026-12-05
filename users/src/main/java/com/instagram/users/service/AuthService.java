package com.instagram.users.service;

import com.instagram.users.dto.LoginRequest;
import com.instagram.users.dto.LoginResponse;
import com.instagram.users.dto.RegisterRequest;
import com.instagram.users.dto.RegisterResponse;

/** Registration and login. */
public interface AuthService {

    /**
     * Creates a user with a bcrypt-hashed password.
     *
     * @param request the validated registration data
     * @return the new user's id and username
     */
    RegisterResponse register(RegisterRequest request);

    /**
     * Verifies the credentials and issues an access token.
     *
     * @param request the login data
     * @return the token and its lifetime in seconds
     */
    LoginResponse login(LoginRequest request);
}
