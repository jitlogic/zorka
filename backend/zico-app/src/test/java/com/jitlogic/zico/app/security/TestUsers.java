package com.jitlogic.zico.app.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Local users for tests: {@code alice} ({@code USER}) and {@code bob} ({@code ADMIN}), bcrypt hashed at runtime
 * with strength 4 (fast). Passwords are {@link #ALICE_PASSWORD} and {@link #BOB_PASSWORD}.
 */
public final class TestUsers {

    public static final String ALICE = "alice";
    public static final String ALICE_PASSWORD = "alice-secret";
    public static final String BOB = "bob";
    public static final String BOB_PASSWORD = "bob-secret";

    private static final BCryptPasswordEncoder BCRYPT = new BCryptPasswordEncoder(4);
    private static final String ALICE_HASH = "{bcrypt}" + BCRYPT.encode(ALICE_PASSWORD);
    private static final String BOB_HASH = "{bcrypt}" + BCRYPT.encode(BOB_PASSWORD);

    private TestUsers() {}

    /** Registers both users as {@code zico.security.users} for a {@code @DynamicPropertySource}. */
    public static void register(DynamicPropertyRegistry registry) {
        for (String property : properties()) {
            int eq = property.indexOf('=');
            registry.add(property.substring(0, eq), () -> property.substring(eq + 1));
        }
    }

    /** Both users as {@code key=value} strings, e.g. as {@code --key=value} command-line arguments. */
    public static String[] properties() {
        List<String> p = new ArrayList<>();
        p.add("zico.security.users[0].username=" + ALICE);
        p.add("zico.security.users[0].password=" + ALICE_HASH);
        p.add("zico.security.users[0].roles[0]=USER");
        p.add("zico.security.users[1].username=" + BOB);
        p.add("zico.security.users[1].password=" + BOB_HASH);
        p.add("zico.security.users[1].roles[0]=ADMIN");
        return p.toArray(String[]::new);
    }
}
