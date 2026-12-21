package org.springframework.security.oauth2.server.resource.introspection;

/** Fake of the failure of an inactive or unknown opaque token. */
public class BadOpaqueTokenException extends OAuth2IntrospectionException {

    public BadOpaqueTokenException(String message) {
        super(message);
    }
}
