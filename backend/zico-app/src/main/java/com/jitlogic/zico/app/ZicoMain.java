package com.jitlogic.zico.app;

import com.jitlogic.zico.app.cli.ZicoCommand;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import picocli.CommandLine;

/**
 * Start-Class of the jar: starts the server, or runs one of the tool commands ({@link ZicoCommand}) without a Spring
 * context. Holds no static reference to Spring; the server starts through {@link ZicoApplication#main}.
 */
public final class ZicoMain {

    private static final String CLI_LOGBACK = "logback-cli.xml";

    private ZicoMain() {
    }

    /**
     * The dispatch rule: the arguments for the server, or {@code null} for a tool command. The server runs for no
     * arguments, for {@code serve} (word removed) and for a first argument starting with {@code --} other than
     * {@code --help} / {@code --version}.
     */
    public static String[] serverArgs(String[] args) {
        if (args.length == 0) {
            return args;
        }
        String first = args[0];
        if (first.equals("serve")) {
            return Arrays.copyOfRange(args, 1, args.length);
        }
        if (first.startsWith("--") && !first.equals("--help") && !first.equals("--version")) {
            return args;
        }
        return null;
    }

    public static void main(String[] args) {
        String[] rest = serverArgs(args);
        if (rest != null) {
            ZicoApplication.main(rest);
            return;
        }
        if (System.getProperty("logback.configurationFile") == null) {
            System.setProperty("logback.configurationFile", CLI_LOGBACK);
        }
        System.exit(run(args, System.out, System.err));
    }

    /**
     * Runs a tool command.
     *
     * @return the exit code: 0 done, 1 nothing found, 2 usage or other error (message on {@code err})
     */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        PrintWriter o = writer(out);
        PrintWriter e = writer(err);
        try {
            CommandLine cl = new CommandLine(new ZicoCommand());
            cl.setCaseInsensitiveEnumValuesAllowed(true);
            cl.setOut(o);
            cl.setErr(e);
            cl.setExecutionExceptionHandler((ex, cmd, parsed) -> {
                String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getName();
                cmd.getErr().println("zico: " + msg);
                return 2;
            });
            return cl.execute(args);
        } finally {
            o.flush();
            e.flush();
        }
    }

    /** UTF-8 whatever the charset of the stream. */
    private static PrintWriter writer(PrintStream s) {
        return new PrintWriter(new OutputStreamWriter(s, StandardCharsets.UTF_8));
    }
}
