package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.app.ZicoMain;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Captured result of {@link ZicoMain#run}. */
final class CliRun {

    final int code;
    final String out;
    final String err;

    private CliRun(int code, String out, String err) {
        this.code = code;
        this.out = out;
        this.err = err;
    }

    static CliRun ofCaptured(int code, String out, String err) {
        return new CliRun(code, out, err);
    }

    static CliRun of(String... args) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        int code = ZicoMain.run(args, new PrintStream(o, true, StandardCharsets.UTF_8),
                new PrintStream(e, true, StandardCharsets.UTF_8));
        return new CliRun(code, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
    }

    /** Non-blank stdout lines. */
    String[] lines() {
        return out.isEmpty() ? new String[0] : out.stripTrailing().split("\n");
    }
}
