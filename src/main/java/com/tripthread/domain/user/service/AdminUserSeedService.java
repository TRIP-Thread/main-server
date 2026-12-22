package com.tripthread.domain.user.service;

public interface AdminUserSeedService {

    /** 동일 이메일의 활성 ADMIN이 이미 존재하는 경우에만 false를 반환한다. */
    boolean createAdminIfAbsent(String email, String passwordHash, String nickname);
}
