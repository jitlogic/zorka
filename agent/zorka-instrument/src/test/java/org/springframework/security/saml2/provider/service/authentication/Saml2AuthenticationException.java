package org.springframework.security.saml2.provider.service.authentication;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.saml2.core.Saml2Error;

/** Fake of a SAML 2.0 authentication failure: its error has a getter of its own, and there is no {@code getError()}. */
public class Saml2AuthenticationException extends AuthenticationException {

    private final Saml2Error error;

    public Saml2AuthenticationException(Saml2Error error, String message) {
        super(message);
        this.error = error;
    }

    public Saml2Error getSaml2Error() {
        return error;
    }
}
