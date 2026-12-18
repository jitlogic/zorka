package com.jitlogic.zico.app.cli;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Function;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import picocli.CommandLine.Command;

/** Hashes a password for {@code zico.security.users[].password}. No Spring context is started. */
@Command(name = "passwd", mixinStandardHelpOptions = true,
        description = "Print the {bcrypt} hash of a password. On a terminal it asks twice without echo; "
                + "otherwise it reads one line from standard input. Exit 0: done, 2: error.")
final class PasswdCommand extends ToolCommand {

    @Override
    public Integer call() throws IOException {
        String password = hasTerminal() ? fromConsole(System.console()) : fromStdin();
        out().println(PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password));
        return 0;
    }

    /**
     * The console only when it is interactive: on JDK 22+ {@code System.console()} also exists for piped input, and
     * {@code isTerminal()} tells (reflectively, it is not in JDK 21).
     */
    private static boolean hasTerminal() {
        Console c = System.console();
        if (c == null) {
            return false;
        }
        try {
            return (boolean) Console.class.getMethod("isTerminal").invoke(c);
        } catch (NoSuchMethodException e) {
            return true; // JDK before 22: a Console exists only on a terminal
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static String fromConsole(Console console) {
        return confirmed(prompt -> console.readPassword(prompt));
    }

    /** Asks twice through {@code ask}; an empty password or a mismatch is an error. */
    static String confirmed(Function<String, char[]> ask) {
        char[] first = ask.apply("Password: ");
        if (first == null || first.length == 0) {
            throw new IllegalArgumentException("empty password");
        }
        char[] second = ask.apply("Repeat password: ");
        if (!Arrays.equals(first, second)) {
            throw new IllegalArgumentException("passwords do not match");
        }
        return new String(first);
    }

    private static String fromStdin() throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = in.readLine();
        if (line == null || line.isEmpty()) {
            throw new IllegalArgumentException("empty password: expected one line on standard input");
        }
        return line;
    }
}
