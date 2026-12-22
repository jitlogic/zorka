package org.springframework.security.saml2.core;

/** Fake of the SAML 2.0 error value object. */
public final class Saml2Error {

    private final String errorCode;

    public Saml2Error(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
