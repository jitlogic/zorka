package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

class LocalUsersTest {

    private static final PasswordEncoder ENCODER = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private static final String HASH = "{bcrypt}$2a$04$abcdefghijklmnopqrstuuJ2X3n3dUWqJrxQk3dIhm0XQ8V6t7y1G";

    // --- context level: invalid users fail startup

    @Test
    void startupFailsOnAPasswordWithoutBcryptPrefix() {
        assertStartupFails("zico.security.users[0] (carol)",
                "zico.security.users[0].username=carol", "zico.security.users[0].password={noop}secret");
    }

    @Test
    void startupFailsOnADuplicateUsername() {
        assertStartupFails("zico.security.users[1] (carol)",
                "zico.security.users[0].username=carol", "zico.security.users[0].password=" + HASH,
                "zico.security.users[1].username=carol", "zico.security.users[1].password=" + HASH);
    }

    @Test
    void startupFailsOnAnUnknownRole() {
        assertStartupFails("zico.security.users[0] (carol)",
                "zico.security.users[0].username=carol", "zico.security.users[0].password=" + HASH,
                "zico.security.users[0].roles[0]=SUPERUSER");
    }

    private static void assertStartupFails(String message, String... properties) {
        assertThatThrownBy(() -> GeneratedAdminTest.start(properties).close())
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(message);
    }

    // --- unit level

    private static ZicoSecurityProperties.User user(String name, String password, String... roles) {
        ZicoSecurityProperties.User u = new ZicoSecurityProperties.User();
        u.setUsername(name);
        u.setPassword(password);
        if (roles.length > 0) {
            u.setRoles(new ArrayList<>(List.of(roles)));
        }
        return u;
    }

    private static List<String> authorities(UserDetails user) {
        return user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void configuredUsersKeepTheirHashAndGetRoleAuthorities() {
        LocalUsers users = LocalUsers.build(List.of(user("alice", HASH), user("bob", HASH, "admin")),
                SecurityMode.LOCAL, ENCODER);

        assertThat(users.generatedPassword()).isNull();
        assertThat(users.users()).extracting(UserDetails::getUsername).containsExactly("alice", "bob");
        assertThat(users.users().get(0).getPassword()).isEqualTo(HASH);
        assertThat(authorities(users.users().get(0))).containsExactly("ROLE_USER");
        assertThat(authorities(users.users().get(1))).containsExactly("ROLE_ADMIN");
    }

    @Test
    void passwordWithoutBcryptPrefixNamesTheUser() {
        assertThatThrownBy(() -> LocalUsers.build(List.of(user("alice", HASH), user("bob", "{noop}secret")),
                SecurityMode.LOCAL, ENCODER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.users[1] (bob)")
                .hasMessageContaining("{bcrypt}");
    }

    @Test
    void duplicateUsernameNamesTheUser() {
        assertThatThrownBy(() -> LocalUsers.build(List.of(user("alice", HASH), user("alice", HASH)),
                SecurityMode.LOCAL, ENCODER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.users[1] (alice)")
                .hasMessageContaining("duplicate");
        assertThatThrownBy(() -> LocalUsers.build(List.of(user("alice", HASH), user("Alice", HASH)),
                SecurityMode.LOCAL, ENCODER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.users[1] (Alice)")
                .hasMessageContaining("duplicate");
    }

    @Test
    void emptyUsernameNamesTheIndex() {
        assertThatThrownBy(() -> LocalUsers.build(List.of(user(" ", HASH)), SecurityMode.LOCAL, ENCODER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.users[0]")
                .hasMessageContaining("username");
    }

    @Test
    void unknownRoleNamesTheUserAndTheRole() {
        assertThatThrownBy(() -> LocalUsers.build(List.of(user("alice", HASH, "USER", "ROOT")),
                SecurityMode.LOCAL, ENCODER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.users[0] (alice)")
                .hasMessageContaining("ROOT");
    }

    @Test
    void noUsersInLocalModeGeneratesAnAdmin() {
        LocalUsers users = LocalUsers.build(List.of(), SecurityMode.LOCAL, ENCODER);

        assertThat(users.generatedPassword()).matches("[A-Za-z0-9_-]{24}");
        assertThat(users.users()).singleElement().satisfies(admin -> {
            assertThat(admin.getUsername()).isEqualTo("admin");
            assertThat(authorities(admin)).containsExactly("ROLE_ADMIN");
            assertThat(admin.getPassword()).startsWith("{bcrypt}");
            assertThat(ENCODER.matches(users.generatedPassword(), admin.getPassword())).isTrue();
        });
    }

    @Test
    void generatedPasswordDiffersPerCall() {
        assertThat(LocalUsers.build(List.of(), SecurityMode.LOCAL, ENCODER).generatedPassword())
                .isNotEqualTo(LocalUsers.build(List.of(), SecurityMode.LOCAL, ENCODER).generatedPassword());
    }

    @Test
    void noAdminIsGeneratedInSsoOrDisabledMode() {
        for (SecurityMode mode : List.of(SecurityMode.SSO, SecurityMode.DISABLED)) {
            LocalUsers users = LocalUsers.build(List.of(), mode, ENCODER);

            assertThat(users.generatedPassword()).as("%s", mode).isNull();
            assertThat(users.users()).as("%s", mode).isEmpty();
        }
    }
}
