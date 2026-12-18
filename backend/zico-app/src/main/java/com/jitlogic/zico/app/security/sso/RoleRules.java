package com.jitlogic.zico.app.security.sso;

import com.jitlogic.zico.app.security.ZicoSecurityProperties.Oauth2;
import com.jitlogic.zico.app.security.ZicoSecurityProperties.Rule;
import com.jitlogic.zico.app.security.ZicoSecurityProperties.SsoRole;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;

/**
 * Roles of SSO users from {@code zico.security.oauth2.rules}: the highest role among the matching rules, else
 * {@code default-role}, added as {@code ROLE_<role>} to the authorities of the sign-in. OIDC users match on
 * {@code preferred_username}, verified email and groups; other OAuth2 users (e.g. GitHub) only on attribute
 * {@code login}. Authorities without an OAuth2 user (local users) are returned unchanged.
 */
public class RoleRules implements GrantedAuthoritiesMapper {

    private static final Logger log = LoggerFactory.getLogger(RoleRules.class);
    private static final String PREFIX = "zico.security.oauth2.rules";

    private final List<Rule> rules;
    private final SsoRole defaultRole;
    private final String groupsClaim;
    private final String registrationId;

    /**
     * @param config         {@code zico.security.oauth2}
     * @param registrationId the single configured registration (the mapper API does not pass it)
     * @throws IllegalStateException naming {@code zico.security.oauth2.rules[i]} for a rule without a role (or with
     *                               {@code NONE}) or without any condition
     */
    public RoleRules(Oauth2 config, String registrationId) {
        this.rules = List.copyOf(config.getRules());
        this.defaultRole = config.getDefaultRole() == null ? SsoRole.NONE : config.getDefaultRole();
        this.groupsClaim = config.getGroupsClaim();
        this.registrationId = registrationId;
        for (int i = 0; i < rules.size(); i++) {
            validate(i, rules.get(i));
        }
    }

    private void validate(int index, Rule rule) {
        String where = PREFIX + "[" + index + "]: ";
        if (rule.getRole() == null || rule.getRole() == SsoRole.NONE) {
            throw new IllegalStateException(where + "role must be USER or ADMIN");
        }
        if (isBlank(rule.getRegistration()) && isEmpty(rule.getEmails()) && isEmpty(rule.getEmailDomains())
                && isEmpty(rule.getLogins()) && isEmpty(rule.getGroups())) {
            throw new IllegalStateException(where + "needs at least one condition "
                    + "(registration, emails, email-domains, logins or groups)");
        }
        if (!isBlank(rule.getRegistration()) && !rule.getRegistration().equals(registrationId)) {
            log.warn("{}[{}] names registration '{}', but the configured registration is '{}'; the rule never "
                    + "matches", PREFIX, index, rule.getRegistration(), registrationId);
        }
    }

    @Override
    public Collection<? extends GrantedAuthority> mapAuthorities(Collection<? extends GrantedAuthority> authorities) {
        OAuth2UserAuthority user = authorities.stream()
                .filter(OAuth2UserAuthority.class::isInstance)
                .map(OAuth2UserAuthority.class::cast)
                .findFirst().orElse(null);
        if (user == null) {
            return authorities;
        }
        Identity identity = Identity.of(user, groupsClaim);
        SsoRole role = defaultRole;
        boolean matched = false;
        for (Rule rule : rules) {
            if (matches(rule, identity) && (!matched || rule.getRole().compareTo(role) > 0)) {
                role = rule.getRole();
                matched = true;
            }
        }
        log.info("SSO sign-in: {}, verified email {}, role {}", identity.name(),
                identity.email() == null ? "-" : identity.email(), role);
        List<GrantedAuthority> result = new ArrayList<>(authorities);
        if (role != SsoRole.NONE) {
            result.add(new SimpleGrantedAuthority("ROLE_" + role.name()));
        }
        return result;
    }

    private boolean matches(Rule rule, Identity user) {
        if (!isBlank(rule.getRegistration()) && !rule.getRegistration().equals(registrationId)) {
            return false;
        }
        if (!isEmpty(rule.getEmails())
                && (user.email() == null || rule.getEmails().stream().noneMatch(user.email()::equalsIgnoreCase))) {
            return false;
        }
        if (!isEmpty(rule.getEmailDomains())) {
            String domain = user.email() == null ? null : user.email().substring(user.email().lastIndexOf('@') + 1);
            if (domain == null || rule.getEmailDomains().stream().noneMatch(domain::equalsIgnoreCase)) {
                return false;
            }
        }
        if (!isEmpty(rule.getLogins())
                && (user.login() == null || rule.getLogins().stream().noneMatch(user.login()::equalsIgnoreCase))) {
            return false;
        }
        return isEmpty(rule.getGroups()) || rule.getGroups().stream().anyMatch(user.groups()::contains);
    }

    private static boolean isEmpty(List<String> values) {
        return values == null || values.isEmpty();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * What rules can match on.
     *
     * @param name   login or {@code sub}, for the log
     * @param login  {@code preferred_username} (OIDC) or {@code login} (OAuth2), or {@code null}
     * @param email  verified email (OIDC only), or {@code null}
     * @param groups groups from the groups claim (OIDC only)
     */
    private record Identity(String name, String login, String email, List<String> groups) {

        static Identity of(OAuth2UserAuthority user, String groupsClaim) {
            Map<String, Object> attributes = user.getAttributes();
            if (user instanceof OidcUserAuthority) {
                String login = string(attributes.get("preferred_username"));
                Object verified = attributes.get("email_verified");
                boolean isVerified = Boolean.TRUE.equals(verified)
                        || verified instanceof String s && s.equalsIgnoreCase("true");
                String email = string(attributes.get("email"));
                return new Identity(nameOf(login, attributes, user), login,
                        isVerified && email != null && email.contains("@") ? email.toLowerCase(Locale.ROOT) : null,
                        groups(groupsClaim == null ? null : attributes.get(groupsClaim)));
            }
            String login = string(attributes.get("login"));
            return new Identity(nameOf(login, attributes, user), login, null, List.of());
        }

        private static String nameOf(String login, Map<String, Object> attributes, OAuth2UserAuthority user) {
            if (login != null) {
                return login;
            }
            String sub = string(attributes.get("sub"));
            if (sub != null) {
                return sub;
            }
            return user.getUserNameAttributeName() == null ? "?"
                    : String.valueOf(attributes.get(user.getUserNameAttributeName()));
        }

        private static List<String> groups(Object claim) {
            if (claim instanceof String s) {
                return List.of(s);
            }
            if (claim instanceof Collection<?> c) {
                return c.stream().filter(Objects::nonNull).map(Object::toString).toList();
            }
            return List.of();
        }

        private static String string(Object value) {
            return value == null ? null : value.toString();
        }
    }
}
