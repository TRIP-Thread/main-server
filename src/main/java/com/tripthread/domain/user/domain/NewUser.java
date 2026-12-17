package com.tripthread.domain.user.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class NewUser {

    private Long id;
    private final String email;
    private final String passwordHash;
    private final String nickname;
}
