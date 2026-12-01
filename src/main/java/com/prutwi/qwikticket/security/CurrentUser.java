package com.prutwi.qwikticket.security;

import com.prutwi.qwikticket.common.AppException;
import com.prutwi.qwikticket.common.ForbiddenException;
import com.prutwi.qwikticket.domain.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Convenience accessor so controllers never touch the SecurityContext directly.
 * Every protected endpoint funnels through {@link #require()}.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UserPrincipal require() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal principal)) {
            throw new AppException(401, "You need to sign in to continue.");
        }
        return principal;
    }

    public static UserPrincipal orNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal p ? p : null;
    }

    public static long requireId() {
        return require().id();
    }

    public static void requireRole(Role... roles) {
        UserPrincipal principal = require();
        for (Role role : roles) {
            if (principal.role() == role) {
                return;
            }
        }
        throw new ForbiddenException("This action requires a different account type.");
    }
}
