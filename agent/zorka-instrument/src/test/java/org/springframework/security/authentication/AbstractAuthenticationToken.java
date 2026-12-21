package org.springframework.security.authentication;

import org.springframework.security.core.Authentication;

/** Fake base of the token classes: holds a principal and credentials, as the real tokens do. */
public abstract class AbstractAuthenticationToken implements Authentication {

    private final Object principal;
    private final Object credentials;
    private final boolean authenticated;

    protected AbstractAuthenticationToken(Object principal, Object credentials, boolean authenticated) {
        this.principal = principal;
        this.credentials = credentials;
        this.authenticated = authenticated;
    }

    @Override
    public Object getCredentials() {
        return credentials;
    }

    @Override
    public Object getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return String.valueOf(principal);
    }

    @Override
    public boolean isAuthenticated() {
        return authenticated;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "[principal=" + principal + ", credentials=" + credentials + "]";
    }
}
