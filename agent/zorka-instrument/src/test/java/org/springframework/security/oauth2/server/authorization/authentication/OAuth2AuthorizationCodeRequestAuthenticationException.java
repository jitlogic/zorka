package org.springframework.security.oauth2.server.authorization.authentication;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

/** Fake of a refused authorization request. */
public class OAuth2AuthorizationCodeRequestAuthenticationException extends OAuth2AuthenticationException {

    public OAuth2AuthorizationCodeRequestAuthenticationException(OAuth2Error error, String message) {
        super(error, message);
    }
}
