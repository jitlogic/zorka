package org.springframework.security.authorization;

import org.springframework.security.core.Authentication;

import java.util.function.Supplier;

/**
 * Fake of Spring Security's authorization manager in its 6.4 shape: {@code authorize} defaults to {@code check}.
 * {@code check} has a default here too (it is abstract in 6.0–6.5 and gone in 7.0), so that a manager can be
 * written in the 6.x shape (only {@code check}) or the 7.x shape (only {@code authorize}).
 */
public interface AuthorizationManager<T> {

    default AuthorizationDecision check(Supplier<Authentication> authentication, T object) {
        throw new UnsupportedOperationException("check");
    }

    default AuthorizationResult authorize(Supplier<Authentication> authentication, T object) {
        return check(authentication, object);
    }
}
