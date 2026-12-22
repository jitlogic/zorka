package org.springframework.security.oauth2.core;

/** Fake of the grant type value object. */
public final class AuthorizationGrantType {

    private final String value;

    public AuthorizationGrantType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
