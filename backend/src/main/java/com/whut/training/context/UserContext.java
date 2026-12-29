package com.whut.training.context;

import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

/** Only Spring Security owns the request context. Never propagate bearer credentials to business code. */
public final class UserContext {
    private UserContext() {}

    public static Authentication authenticated(User user) {
        if (user == null || user.getRole() == null) throw new BadCredentialsException("invalid access token");
        var role = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());
        var authorities = user.getRole() == UserRole.SUPER_ADMIN
                ? List.of(role, new SimpleGrantedAuthority("ROLE_ADMIN")) : List.of(role);
        return UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
    }

    public static User requireAdmin() {
        return requireRole(UserRole.ADMIN);
    }

    public static User requireSuperAdmin() {
        return requireRole(UserRole.SUPER_ADMIN);
    }

    private static User requireRole(UserRole role) {
        User user = getCurrentUser();
        if (user == null) throw new BusinessException(401, "请先登录");
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (!auth.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_" + role.name()))) {
            throw new BusinessException(403, "权限不足");
        }
        return user;
    }

    public static User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof User user ? user : null;
    }
}
