package com.tripthread.domain.user.service;

public interface UserService {

    boolean existsByEmailIncludingWithdrawn(String email);

    boolean existsByNicknameIncludingWithdrawn(String nickname);
}
