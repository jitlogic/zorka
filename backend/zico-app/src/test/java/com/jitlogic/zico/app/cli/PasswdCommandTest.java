package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

class PasswdCommandTest {

    private static CliRun passwd(String stdin) {
        InputStream saved = System.in;
        System.setIn(new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)));
        try {
            return CliRun.of("passwd");
        } finally {
            System.setIn(saved);
        }
    }

    @Test
    void hashesTheLineOfStdin() {
        CliRun r = passwd("secret\n");
        assertThat(r.code).isZero();
        assertThat(r.lines()).hasSize(1);
        String hash = r.lines()[0];
        assertThat(hash).startsWith("{bcrypt}$2");
        assertThat(PasswordEncoderFactories.createDelegatingPasswordEncoder().matches("secret", hash)).isTrue();
        assertThat(PasswordEncoderFactories.createDelegatingPasswordEncoder().matches("other", hash)).isFalse();
        assertThat(r.err).isEmpty();
    }

    @Test
    void lineEndingAndNonAsciiPasswordsWork() {
        String hash = passwd("pässwörd €\r\nignored\n").lines()[0];
        assertThat(PasswordEncoderFactories.createDelegatingPasswordEncoder().matches("pässwörd €", hash)).isTrue();
        assertThat(passwd("no newline").code).isZero();
    }

    @Test
    void emptyInputExitsTwo() {
        for (String in : new String[] {"", "\n"}) {
            CliRun r = passwd(in);
            assertThat(r.code).isEqualTo(2);
            assertThat(r.out).isEmpty();
            assertThat(r.err).startsWith("zico: ").contains("empty password");
        }
    }

    @Test
    void consolePasswordIsAskedTwiceAndMustMatch() {
        Deque<String> answers = new ArrayDeque<>(java.util.List.of("pw", "pw"));
        assertThat(PasswdCommand.confirmed(p -> answers.pop().toCharArray())).isEqualTo("pw");
        Deque<String> differing = new ArrayDeque<>(java.util.List.of("pw", "px"));
        assertThatThrownBy(() -> PasswdCommand.confirmed(p -> differing.pop().toCharArray()))
                .hasMessageContaining("do not match");
        assertThatThrownBy(() -> PasswdCommand.confirmed(p -> new char[0])).hasMessageContaining("empty");
        assertThatThrownBy(() -> PasswdCommand.confirmed(p -> null)).hasMessageContaining("empty");
    }
}
