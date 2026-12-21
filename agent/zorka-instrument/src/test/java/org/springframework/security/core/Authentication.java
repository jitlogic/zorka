package org.springframework.security.core;

/** Fake of Spring Security's authentication: a request token before, the authenticated principal after. */
public interface Authentication {

    Object getCredentials();

    Object getPrincipal();

    String getName();

    boolean isAuthenticated();
}
