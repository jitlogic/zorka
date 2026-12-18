package com.jitlogic.zico.app.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code zico.security.*}. A JavaBean rather than a record so that SSO settings can be added without changing a
 * constructor.
 */
@ConfigurationProperties("zico.security")
public class ZicoSecurityProperties {

    /** Whether security is on; {@code false} permits every request without login (development, tests). */
    private boolean enabled = true;

    /** Local users for the console login (Local Mode) and HTTP Basic on {@code /api/**}. */
    private List<User> users = new ArrayList<>();

    /** SSO Mode: role mapping of users signed in through the OAuth2/OIDC registration. */
    private Oauth2 oauth2 = new Oauth2();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<User> getUsers() {
        return users;
    }

    public void setUsers(List<User> users) {
        this.users = users;
    }

    public Oauth2 getOauth2() {
        return oauth2;
    }

    public void setOauth2(Oauth2 oauth2) {
        this.oauth2 = oauth2;
    }

    /** Role of an SSO user; the highest one wins ({@code ADMIN} > {@code USER} > {@code NONE}). */
    public enum SsoRole {
        /** No access to the console. */
        NONE,
        /** Read access to the console. */
        USER,
        /** Everything, including admin actions. */
        ADMIN
    }

    /** {@code zico.security.oauth2.*}: roles of SSO users. */
    public static class Oauth2 {

        /** Role of an SSO user that matches no rule. */
        private SsoRole defaultRole = SsoRole.NONE;

        /** Claim (OIDC ID token or userinfo) holding the user's groups, as a string or a list. */
        private String groupsClaim = "groups";

        /** Role-mapping rules; the highest role among the matching rules wins. */
        private List<Rule> rules = new ArrayList<>();

        public SsoRole getDefaultRole() {
            return defaultRole;
        }

        public void setDefaultRole(SsoRole defaultRole) {
            this.defaultRole = defaultRole;
        }

        public String getGroupsClaim() {
            return groupsClaim;
        }

        public void setGroupsClaim(String groupsClaim) {
            this.groupsClaim = groupsClaim;
        }

        public List<Rule> getRules() {
            return rules;
        }

        public void setRules(List<Rule> rules) {
            this.rules = rules;
        }
    }

    /**
     * A role-mapping rule: matches when every condition it sets matches (any value of a list). Needs a role and at
     * least one condition.
     */
    public static class Rule {

        /** Role granted by the rule: {@code USER} or {@code ADMIN}. */
        private SsoRole role;

        /** Registration id the rule is limited to. */
        private String registration;

        /** Verified emails (OIDC only), case-insensitive. */
        private List<String> emails = new ArrayList<>();

        /** Domains of verified emails (OIDC only), case-insensitive, exact (no subdomains). */
        private List<String> emailDomains = new ArrayList<>();

        /** Logins: {@code preferred_username} (OIDC) or attribute {@code login} (OAuth2, e.g. GitHub). */
        private List<String> logins = new ArrayList<>();

        /** Groups from the groups claim (OIDC only), exact. */
        private List<String> groups = new ArrayList<>();

        public SsoRole getRole() {
            return role;
        }

        public void setRole(SsoRole role) {
            this.role = role;
        }

        public String getRegistration() {
            return registration;
        }

        public void setRegistration(String registration) {
            this.registration = registration;
        }

        public List<String> getEmails() {
            return emails;
        }

        public void setEmails(List<String> emails) {
            this.emails = emails;
        }

        public List<String> getEmailDomains() {
            return emailDomains;
        }

        public void setEmailDomains(List<String> emailDomains) {
            this.emailDomains = emailDomains;
        }

        public List<String> getLogins() {
            return logins;
        }

        public void setLogins(List<String> logins) {
            this.logins = logins;
        }

        public List<String> getGroups() {
            return groups;
        }

        public void setGroups(List<String> groups) {
            this.groups = groups;
        }
    }

    /** One local user. */
    public static class User {

        /** Login name. */
        private String username;

        /** Password hash with the {@code {bcrypt}} prefix. */
        private String password;

        /** Roles: {@code USER} and/or {@code ADMIN} ({@code ADMIN} implies {@code USER}). */
        private List<String> roles = new ArrayList<>(List.of("USER"));

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public List<String> getRoles() {
            return roles;
        }

        public void setRoles(List<String> roles) {
            this.roles = roles;
        }
    }
}
