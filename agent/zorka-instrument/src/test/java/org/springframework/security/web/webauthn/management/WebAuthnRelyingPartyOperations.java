package org.springframework.security.web.webauthn.management;

/** Fake of the WebAuthn relying party operations. */
public interface WebAuthnRelyingPartyOperations {

    Object registerCredential(RelyingPartyRegistrationRequest relyingPartyRegistrationRequest);
}
