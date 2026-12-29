package com.whut.training.controller;

import com.whut.training.context.UserContext;
import com.whut.training.domain.entity.User;
import org.springframework.security.core.context.SecurityContextHolder;

/** Controller unit tests without the servlet filter chain. */
final class TestUserContext {
    private TestUserContext() {}

    static void setCurrentUser(User user) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UserContext.authenticated(user));
        SecurityContextHolder.setContext(context);
    }

    static void clear() {
        SecurityContextHolder.clearContext();
    }
}
