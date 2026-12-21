package org.springframework.security.oauth2.server.resource.introspection;

/** Fake of the failure of an introspection call. */
public class OAuth2IntrospectionException extends RuntimeException {

    public OAuth2IntrospectionException(String message) {
        super(message);
    }
}
