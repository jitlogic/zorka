package org.springframework.security.oauth2.core;

/** Fake of the OAuth 2.0 error value object. */
public final class OAuth2Error {

    private final String errorCode;

    public OAuth2Error(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
