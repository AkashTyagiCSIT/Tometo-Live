package com.tomatolive.auth;

import com.tomatolive.user.UserRole;

public record UserPrincipal(
        Long userId,
        String email,
        UserRole role,
        Long actorId
) {}
