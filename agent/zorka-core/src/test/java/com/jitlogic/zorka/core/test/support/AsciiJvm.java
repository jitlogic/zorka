package com.jitlogic.zorka.core.test.support;

import org.junit.runner.JUnitCore;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.fail;

/**
 * Runs a JUnit class in a child JVM whose default charset is US-ASCII, for code that must not depend on the platform
 * charset: in the UTF-8 JVM of the build such a test would pass either way. The class must not be named like a test
 * Surefire picks up, and should assert the default charset itself.
 */
public class AsciiJvm {

    public static void run(Class<?> checks) throws IOException, InterruptedException {
        File out = File.createTempFile("ascii-jvm", ".log");
        try {
            Process process = new ProcessBuilder(
                    new File(System.getProperty("java.home"), "bin/java").getPath(),
                    "-Dfile.encoding=US-ASCII",
                    "-cp", System.getProperty("java.class.path"),
                    JUnitCore.class.getName(), checks.getName())
                    .redirectErrorStream(true)
                    .redirectOutput(out)
                    .start();
            boolean exited = process.waitFor(60, TimeUnit.SECONDS);
            if (!exited) {
                process.destroyForcibly().waitFor();
            }
            if (!exited || process.exitValue() != 0) {
                fail(checks.getName() + (exited ? " failed" : " timed out") + " in the US-ASCII JVM:\n"
                        + new String(Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8));
            }
        } finally {
            out.delete();
        }
    }
}
