package org.springframework.security.oauth2.server.resource;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

/** Fake of the resource server's failure: a subclass that keeps its class name as the reason. */
public class InvalidBearerTokenException extends OAuth2AuthenticationException {

    public InvalidBearerTokenException(String message) {
        super(new OAuth2Error("invalid_token"), message);
    }
}
