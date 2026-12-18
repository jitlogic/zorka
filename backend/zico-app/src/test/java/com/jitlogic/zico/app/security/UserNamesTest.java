package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

class UserNamesTest {

    @Test
    void localUserIsShownByUsername() {
        var auth = UsernamePasswordAuthenticationToken.authenticated("alice", null,
                AuthorityUtils.createAuthorityList("ROLE_USER"));

        assertThat(UserNames.display(auth)).isEqualTo("alice");
    }

    @Test
    void nobodyIsShownWithoutAnAuthenticatedUser() {
        assertThat(UserNames.display(null)).isNull();
        assertThat(UserNames.display(new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isNull();
        assertThat(UserNames.display(UsernamePasswordAuthenticationToken.unauthenticated("alice", "pw"))).isNull();
    }

    private static OAuth2AuthenticationToken oidc(Map<String, Object> claims) {
        OidcIdToken token = new OidcIdToken("t", Instant.now(), Instant.now().plusSeconds(60), claims);
        DefaultOidcUser user = new DefaultOidcUser(AuthorityUtils.createAuthorityList("ROLE_USER"), token);
        return new OAuth2AuthenticationToken(user, user.getAuthorities(), "corp");
    }

    @Test
    void oidcUserIsShownByPreferredUsernameElseEmailElseSubject() {
        assertThat(UserNames.display(oidc(Map.of("sub", "s-1", "preferred_username", "ann",
                "email", "ann@example.com")))).isEqualTo("ann");
        assertThat(UserNames.display(oidc(Map.of("sub", "s-1", "email", "ann@example.com"))))
                .isEqualTo("ann@example.com");
        assertThat(UserNames.display(oidc(Map.of("sub", "s-1")))).isEqualTo("s-1");
    }

    @Test
    void oauth2UserIsShownByLoginFirst() {
        DefaultOAuth2User user = new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"),
                Map.of("id", 42, "login", "octocat", "email", "o@example.com"), "id");
        var auth = new OAuth2AuthenticationToken(user, user.getAuthorities(), "github");

        assertThat(UserNames.display(auth)).isEqualTo("octocat");
        assertThat(auth.getName()).isEqualTo("42");
    }
}
