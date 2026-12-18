package com.jitlogic.zico.app.security;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Validated local users from {@code zico.security.users}, plus the generated {@code admin} of a first start in
 * Local Mode with no users configured.
 *
 * @param users             the users, in configuration order
 * @param generatedPassword the clear-text password of the generated {@code admin}, or {@code null} if none was
 *                          generated
 */
public record LocalUsers(List<UserDetails> users, String generatedPassword) {

    static final String ADMIN = "admin";
    private static final String PREFIX = "zico.security.users";
    private static final Set<String> ROLES = Set.of("USER", "ADMIN");
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Validates {@code configured} and builds the users; with none configured in {@link SecurityMode#LOCAL},
     * generates {@code admin} with role {@code ADMIN} and a random password.
     *
     * @throws IllegalStateException naming {@code zico.security.users[i]} and the username when a password lacks
     *                               the {@code {bcrypt}} prefix, a username is empty or repeated, or a role is
     *                               unknown
     */
    public static LocalUsers build(List<ZicoSecurityProperties.User> configured, SecurityMode mode,
            PasswordEncoder encoder) {
        if (configured.isEmpty()) {
            if (mode != SecurityMode.LOCAL) {
                return new LocalUsers(List.of(), null);
            }
            String password = randomPassword();
            UserDetails admin = User.withUsername(ADMIN).password(encoder.encode(password)).roles("ADMIN").build();
            return new LocalUsers(List.of(admin), password);
        }
        List<UserDetails> users = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < configured.size(); i++) {
            users.add(validate(i, configured.get(i), names));
        }
        return new LocalUsers(List.copyOf(users), null);
    }

    private static UserDetails validate(int index, ZicoSecurityProperties.User user, Set<String> names) {
        String name = user.getUsername();
        if (name == null || name.isBlank()) {
            throw new IllegalStateException(PREFIX + "[" + index + "]: username must not be empty");
        }
        String where = PREFIX + "[" + index + "] (" + name + "): ";
        if (!names.add(name.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException(where + "duplicate username");
        }
        String password = user.getPassword();
        if (password == null || !password.startsWith("{bcrypt}")) {
            throw new IllegalStateException(where + "password must be a bcrypt hash starting with {bcrypt}");
        }
        List<String> roles = new ArrayList<>();
        for (String role : user.getRoles() == null ? List.<String>of() : user.getRoles()) {
            String normalized = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
            if (!ROLES.contains(normalized)) {
                throw new IllegalStateException(where + "unknown role '" + role + "' (expected USER or ADMIN)");
            }
            roles.add(normalized);
        }
        return User.withUsername(name).password(password).roles(roles.toArray(String[]::new)).build();
    }

    private static String randomPassword() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
