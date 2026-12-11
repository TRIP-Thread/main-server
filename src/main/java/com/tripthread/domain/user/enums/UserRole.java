package com.tripthread.domain.user.enums;

public enum UserRole {
    USER,
    ADMIN;

    public String asAuthority() {
        return "ROLE_" + name();
    }
}
