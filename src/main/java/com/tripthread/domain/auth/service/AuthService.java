package com.tripthread.domain.auth.service;

public interface AuthService {

    boolean isEmailAvailable(String email);

    boolean isNicknameAvailable(String nickname);
}
