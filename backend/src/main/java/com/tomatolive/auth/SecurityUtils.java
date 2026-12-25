package com.tomatolive.auth;

import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.user.UserRole;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {
    private SecurityUtils() {}

    public static UserPrincipal requirePrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal principal)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return principal;
    }

    public static boolean isAdmin(UserPrincipal p) {
        return p.role() == UserRole.ADMIN;
    }

    public static void requireRiderSelfOrAdmin(UserPrincipal p, Long riderId) {
        if (isAdmin(p)) return;
        if (p.role() != UserRole.RIDER || p.actorId() == null || !p.actorId().equals(riderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Not authorized to act on rider #" + riderId);
        }
    }

    public static void requireRole(UserPrincipal p, UserRole... allowed) {
        for (UserRole r : allowed) {
            if (p.role() == r) return;
        }
        throw new ApiException(ErrorCode.FORBIDDEN, "Role " + p.role() + " is not permitted for this operation");
    }
}
