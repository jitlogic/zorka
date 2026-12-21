package org.springframework.security.authorization;

/** Fake of Spring Security's authorization decision. */
public class AuthorizationDecision implements AuthorizationResult {

    private final boolean granted;

    public AuthorizationDecision(boolean granted) {
        this.granted = granted;
    }

    @Override
    public boolean isGranted() {
        return granted;
    }
}
