package com.jitlogic.zico.app.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;

/** The name the console shows for the signed-in user (header user menu). */
public final class UserNames {

    private UserNames() {}

    /**
     * The username of a local user; for an SSO user the attribute {@code login}, else {@code preferred_username},
     * else {@code email}, else the principal name (an OIDC {@code sub} is not readable); {@code null} when nobody is
     * signed in, which includes security being disabled.
     */
    public static String display(Authentication auth) {
        if (auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()) {
            return null;
        }
        if (auth.getPrincipal() instanceof OAuth2User user) {
            for (String attribute : SSO_NAME_ATTRIBUTES) {
                if (user.getAttributes().get(attribute) instanceof Object value && !value.toString().isBlank()) {
                    return value.toString();
                }
            }
        }
        return auth.getName();
    }

    private static final String[] SSO_NAME_ATTRIBUTES = {"login", "preferred_username", "email"};
}
