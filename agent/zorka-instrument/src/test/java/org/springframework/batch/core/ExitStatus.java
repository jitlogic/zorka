package org.springframework.batch.core;

/** Fake of Spring Batch's exit status. */
public class ExitStatus {

    private final String exitCode;

    public ExitStatus(String exitCode) {
        this.exitCode = exitCode;
    }

    public String getExitCode() {
        return exitCode;
    }
}
