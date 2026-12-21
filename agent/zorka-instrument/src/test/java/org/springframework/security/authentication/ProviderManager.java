package org.springframework.security.authentication;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

/**
 * Fake of Spring Security's provider manager: asks its one provider, and the parent manager when the provider has
 * no answer, as the real one does when no provider supports the token.
 */
public class ProviderManager implements AuthenticationManager {

    /** What a provider does with a token: returns the result, null for "not mine", or throws. */
    public interface Provider {
        Authentication authenticate(Authentication authentication);
    }

    private final Provider provider;
    private final AuthenticationManager parent;

    public ProviderManager(Provider provider, AuthenticationManager parent) {
        this.provider = provider;
        this.parent = parent;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        Authentication result = provider != null ? provider.authenticate(authentication) : null;
        if (result == null && parent != null) {
            result = parent.authenticate(authentication);
        }
        return result;
    }
}
