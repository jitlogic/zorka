package org.springframework.security.oauth2.core;

import org.springframework.security.core.AuthenticationException;

/** Fake of an OAuth 2.0 authentication failure. */
public class OAuth2AuthenticationException extends AuthenticationException {

    private final OAuth2Error error;

    public OAuth2AuthenticationException(OAuth2Error error, String message) {
        super(message);
        this.error = error;
    }

    public OAuth2Error getError() {
        return error;
    }
}
