package com.jitlogic.zico.app.security.sso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.app.security.ZicoSecurityProperties.Oauth2;
import com.jitlogic.zico.app.security.ZicoSecurityProperties.Rule;
import com.jitlogic.zico.app.security.ZicoSecurityProperties.SsoRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;

/** Spec § Role mapping, one behaviour per test, without Spring. */
@ExtendWith(OutputCaptureExtension.class)
class RoleRulesTest {

    private static final String REG = "corp";

    // --- builders

    private static Rule rule(SsoRole role, Consumer<Rule> conditions) {
        Rule rule = new Rule();
        rule.setRole(role);
        conditions.accept(rule);
        return rule;
    }

    private static Oauth2 config(Rule... rules) {
        Oauth2 config = new Oauth2();
        config.setRules(new ArrayList<>(List.of(rules)));
        return config;
    }

    private static Map<String, Object> claims(Object... keyValues) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "u-123");
        for (int i = 0; i < keyValues.length; i += 2) {
            claims.put((String) keyValues[i], keyValues[i + 1]);
        }
        return claims;
    }

    /** An OIDC user whose ID token carries {@code idClaims} and whose userinfo carries {@code userInfo}. */
    private static OidcUserAuthority oidc(Map<String, Object> idClaims, Map<String, Object> userInfo) {
        OidcIdToken token = new OidcIdToken("token", Instant.now(), Instant.now().plusSeconds(60), idClaims);
        return new OidcUserAuthority(token, userInfo == null ? null : new OidcUserInfo(userInfo));
    }

    private static OidcUserAuthority oidc(Object... keyValues) {
        return oidc(claims(keyValues), null);
    }

    private static OAuth2UserAuthority oauth2(Object... keyValues) {
        return new OAuth2UserAuthority(claims(keyValues), "sub");
    }

    private static List<String> roles(Oauth2 config, GrantedAuthority... given) {
        return roles(new RoleRules(config, REG), given);
    }

    private static List<String> roles(RoleRules rules, GrantedAuthority... given) {
        Collection<? extends GrantedAuthority> mapped = rules.mapAuthorities(List.of(given));
        return mapped.stream().map(GrantedAuthority::getAuthority).filter(a -> a.startsWith("ROLE_")).sorted()
                .toList();
    }

    private static final Rule USER_BY_DOMAIN = rule(SsoRole.USER, r -> r.setEmailDomains(List.of("example.com")));

    // --- OIDC claims

    @Test
    void verifiedEmailInADomainGetsTheRulesRole() {
        assertThat(roles(config(USER_BY_DOMAIN), oidc("email", "ann@example.com", "email_verified", true)))
                .containsExactly("ROLE_USER");
    }

    @Test
    void emailVerifiedAsTheStringTrueCounts() {
        assertThat(roles(config(USER_BY_DOMAIN), oidc("email", "ann@example.com", "email_verified", "true")))
                .containsExactly("ROLE_USER");
    }

    @Test
    void unverifiedOrUnconfirmedEmailNeverMatches() {
        Oauth2 config = config(USER_BY_DOMAIN);

        assertThat(roles(config, oidc("email", "ann@example.com", "email_verified", false))).isEmpty();
        assertThat(roles(config, oidc("email", "ann@example.com", "email_verified", "false"))).isEmpty();
        assertThat(roles(config, oidc("email", "ann@example.com"))).isEmpty();
        assertThat(roles(config, oidc("email_verified", true))).isEmpty();
    }

    @Test
    void emailDomainIsComparedCaseInsensitivelyAndExactly() {
        Oauth2 config = config(USER_BY_DOMAIN);

        assertThat(roles(config, oidc("email", "Ann@EXAMPLE.com", "email_verified", true)))
                .containsExactly("ROLE_USER");
        assertThat(roles(config, oidc("email", "ann@dev.example.com", "email_verified", true))).isEmpty();
        assertThat(roles(config, oidc("email", "ann@example.com.evil.org", "email_verified", true))).isEmpty();
    }

    @Test
    void emailsAreComparedCaseInsensitively() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> r.setEmails(List.of("Boss@Example.com"))));

        assertThat(roles(config, oidc("email", "boss@example.COM", "email_verified", true)))
                .containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oidc("email", "other@example.com", "email_verified", true))).isEmpty();
    }

    @Test
    void oidcLoginIsPreferredUsernameCaseInsensitively() {
        Oauth2 config = config(rule(SsoRole.USER, r -> r.setLogins(List.of("Ann"))));

        assertThat(roles(config, oidc("preferred_username", "ann"))).containsExactly("ROLE_USER");
        assertThat(roles(config, oidc("login", "ann"))).isEmpty();
    }

    @Test
    void groupsComeFromTheGroupsClaimAsListOrStringAndCompareExactly() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> r.setGroups(List.of("zico-admins"))));

        assertThat(roles(config, oidc("groups", List.of("staff", "zico-admins")))).containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oidc("groups", "zico-admins"))).containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oidc("groups", List.of("Zico-Admins")))).isEmpty();
        assertThat(roles(config, oidc())).isEmpty();
    }

    @Test
    void groupsClaimNameIsConfigurable() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> r.setGroups(List.of("ops"))));
        config.setGroupsClaim("roles");

        assertThat(roles(config, oidc("roles", List.of("ops")))).containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oidc("groups", List.of("ops")))).isEmpty();
    }

    @Test
    void userinfoClaimsAreUsedToo() {
        OidcUserAuthority user = oidc(claims(), claims("email", "ann@example.com", "email_verified", true,
                "groups", List.of("zico-admins")));

        assertThat(roles(config(USER_BY_DOMAIN), user)).containsExactly("ROLE_USER");
    }

    // --- non-OIDC (GitHub-style) attributes

    @Test
    void oauth2LoginIsTheLoginAttribute() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> r.setLogins(List.of("OctoCat"))));

        assertThat(roles(config, oauth2("login", "octocat"))).containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oauth2("preferred_username", "octocat"))).isEmpty();
    }

    @Test
    void oauth2EmailsAndGroupsNeverMatch() {
        Oauth2 config = config(USER_BY_DOMAIN,
                rule(SsoRole.USER, r -> r.setEmails(List.of("ann@example.com"))),
                rule(SsoRole.ADMIN, r -> r.setGroups(List.of("zico-admins"))));

        assertThat(roles(config, oauth2("login", "ann", "email", "ann@example.com", "email_verified", true,
                "groups", List.of("zico-admins")))).isEmpty();
    }

    // --- combining conditions and rules

    @Test
    void everyConditionOfARuleMustMatch() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> {
            r.setEmailDomains(List.of("example.com"));
            r.setGroups(List.of("zico-admins"));
        }));

        assertThat(roles(config, oidc("email", "ann@example.com", "email_verified", true,
                "groups", List.of("zico-admins")))).containsExactly("ROLE_ADMIN");
        assertThat(roles(config, oidc("email", "ann@example.com", "email_verified", true))).isEmpty();
        assertThat(roles(config, oidc("groups", List.of("zico-admins")))).isEmpty();
    }

    @Test
    void anyValueOfAListMatches() {
        Oauth2 config = config(rule(SsoRole.USER, r -> r.setEmailDomains(List.of("a.org", "b.org"))));

        assertThat(roles(config, oidc("email", "x@b.org", "email_verified", true))).containsExactly("ROLE_USER");
    }

    @Test
    void anEmptyListIsNoCondition() {
        Oauth2 config = config(rule(SsoRole.USER, r -> {
            r.setLogins(List.of("ann"));
            r.setGroups(List.of());
        }));

        assertThat(roles(config, oidc("preferred_username", "ann"))).containsExactly("ROLE_USER");
    }

    @Test
    void highestRoleWinsWhenUserAndAdminRulesBothMatch() {
        Oauth2 config = config(USER_BY_DOMAIN, rule(SsoRole.ADMIN, r -> r.setGroups(List.of("zico-admins"))));

        assertThat(roles(config, oidc("email", "ann@example.com", "email_verified", true,
                "groups", List.of("zico-admins")))).containsExactly("ROLE_ADMIN");
    }

    @Test
    void registrationLimitsARuleToThatRegistration() {
        Oauth2 config = config(
                rule(SsoRole.ADMIN, r -> r.setRegistration("other")),
                rule(SsoRole.USER, r -> r.setRegistration(REG)));

        assertThat(roles(config, oidc())).containsExactly("ROLE_USER");
    }

    @Test
    void registrationCombinesWithOtherConditions() {
        Oauth2 config = config(rule(SsoRole.ADMIN, r -> {
            r.setRegistration("other");
            r.setLogins(List.of("ann"));
        }));

        assertThat(roles(config, oidc("preferred_username", "ann"))).isEmpty();
    }

    @Test
    void noMatchingRuleGivesTheDefaultRole() {
        Oauth2 none = config(USER_BY_DOMAIN);
        Oauth2 user = config(USER_BY_DOMAIN);
        user.setDefaultRole(SsoRole.USER);

        assertThat(roles(none, oidc())).isEmpty();
        assertThat(roles(user, oidc())).containsExactly("ROLE_USER");
    }

    @Test
    void givenAuthoritiesAreKept() {
        OidcUserAuthority user = oidc("email", "ann@example.com", "email_verified", true);
        GrantedAuthority scope = AuthorityUtils.createAuthorityList("SCOPE_openid").get(0);

        List<GrantedAuthority> mapped =
                List.copyOf(new RoleRules(config(USER_BY_DOMAIN), REG).mapAuthorities(List.of(user, scope)));

        assertThat(mapped).contains(user, scope);
    }

    @Test
    void authoritiesWithoutAnOAuth2UserAreUnchanged() {
        Oauth2 config = config();
        config.setDefaultRole(SsoRole.ADMIN);
        List<GrantedAuthority> local = AuthorityUtils.createAuthorityList("ROLE_USER");

        List<GrantedAuthority> mapped = List.copyOf(new RoleRules(config, REG).mapAuthorities(local));

        assertThat(mapped).containsExactlyElementsOf(local);
    }

    @Test
    void signInIsLoggedWithLoginVerifiedEmailAndRole(CapturedOutput output) {
        roles(config(USER_BY_DOMAIN), oidc("preferred_username", "ann", "email", "ann@example.com",
                "email_verified", true));
        roles(config(USER_BY_DOMAIN), oauth2("id", 42));

        assertThat(output.getOut())
                .contains("SSO sign-in: ann, verified email ann@example.com, role USER")
                .contains("SSO sign-in: u-123, verified email -, role NONE");
    }

    // --- validation

    @Test
    void aRuleWithoutConditionsIsRejectedNamingItsIndex() {
        Oauth2 config = config(USER_BY_DOMAIN, rule(SsoRole.ADMIN, r -> r.setEmails(List.of())));

        assertThatThrownBy(() -> new RoleRules(config, REG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.oauth2.rules[1]")
                .hasMessageContaining("condition");
    }

    @Test
    void aRuleWithoutRoleOrWithRoleNoneIsRejectedNamingItsIndex() {
        assertThatThrownBy(() -> new RoleRules(config(rule(null, r -> r.setLogins(List.of("ann")))), REG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.oauth2.rules[0]")
                .hasMessageContaining("role");
        assertThatThrownBy(() -> new RoleRules(config(rule(SsoRole.NONE, r -> r.setLogins(List.of("ann")))), REG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.oauth2.rules[0]")
                .hasMessageContaining("role");
    }

    @Test
    void aRuleNamingAnotherRegistrationIsWarnedAbout(CapturedOutput output) {
        new RoleRules(config(USER_BY_DOMAIN, rule(SsoRole.USER, r -> r.setRegistration("github"))), REG);

        assertThat(output.getOut()).containsPattern("WARN.*zico\\.security\\.oauth2\\.rules\\[1].*github");
        assertThat(output.getOut()).doesNotContain("rules[0]");
    }
}
