package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpWriter;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The tool commands start no Spring context and print nothing but their result. */
class NoSpringTest {

    @TempDir
    static Path dir;

    @BeforeAll
    static void fill() {
        CliTestData.fill(dir);
    }

    @Test
    void commandsPrintOnlyTheirResultToTheGivenStreams() throws Exception {
        Path dump = dir.resolveSibling(dir.getFileName() + "-dump.jsonl");
        try (RawDumpWriter w = new RawDumpWriter(dump)) {
            Fixtures.traces1().forEach(w::write);
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            ex.getRequestBody().readAllBytes();
            ex.sendResponseHeaders(202, -1);
            ex.close();
        });
        server.start();
        PrintStream savedOut = System.out;
        PrintStream savedErr = System.err;
        InputStream savedIn = System.in;
        ByteArrayOutputStream swappedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream swappedErr = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(swappedOut, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(swappedErr, true, StandardCharsets.UTF_8));
            System.setIn(new ByteArrayInputStream("secret\n".getBytes(StandardCharsets.UTF_8)));
            List<CliRun> runs = List.of(
                    CliRun.of("search", "--dir", dir.toString()),
                    CliRun.of("show", "--dir", dir.toString(), CliTestData.DIST_TRACE),
                    CliRun.of("show", "--dir", dir.toString(), CliTestData.ERROR_TRACE, "--stats"),
                    CliRun.of("replay", dump.toString(), "--url", "http://127.0.0.1:" + server.getAddress().getPort()),
                    CliRun.of("passwd"));
            for (CliRun r : runs) {
                assertThat(r.code).isZero();
                assertThat(r.err).isEmpty();
                assertThat(r.out).isNotEmpty();
                for (String line : r.lines()) {
                    assertThat(line).matches("^(\\{.*\\}|\\[.*\\])$|^\\{bcrypt\\}\\$2.*");
                }
            }
            assertThat(runs.get(0).lines()).hasSize(CliTestData.SPAN_COUNT);
            assertThat(runs.get(4).lines()).hasSize(1);
        } finally {
            System.setOut(savedOut);
            System.setErr(savedErr);
            System.setIn(savedIn);
            server.stop(0);
        }
        assertThat(swappedOut.toString(StandardCharsets.UTF_8)).as("System.out").isEmpty();
        assertThat(swappedErr.toString(StandardCharsets.UTF_8)).as("System.err").isEmpty();
    }

    /** Spring is not on the class path of this loader at all: {@code search} and {@code show} must still run. */
    @Test
    void searchAndShowRunWithSpringHidden() throws Exception {
        List<URL> urls = new ArrayList<>();
        String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        for (String p : cp.split(java.io.File.pathSeparator)) {
            if (!p.isEmpty()) {
                urls.add(Path.of(p).toUri().toURL());
            }
        }
        assertThat(urls).as("class path of the tests").hasSizeGreaterThan(5);
        try (SpringlessLoader loader = new SpringlessLoader(urls.toArray(URL[]::new))) {
            assertThat(loader.loadClass("com.jitlogic.zico.app.ZicoMain").getClassLoader()).isSameAs(loader);
            org.junit.jupiter.api.Assertions.assertThrows(ClassNotFoundException.class,
                    () -> loader.loadClass("org.springframework.boot.SpringApplication"));
            

            CliRun search = runIn(loader, "search", "--dir", dir.toString());
            assertThat(search.code).isZero();
            assertThat(search.lines()).hasSize(CliTestData.SPAN_COUNT);
            CliRun show = runIn(loader, "show", "--dir", dir.toString(), CliTestData.DIST_TRACE);
            assertThat(show.code).isZero();
            assertThat(show.out).startsWith("{\"traceId\":\"" + CliTestData.DIST_TRACE + "\"");
            CliRun tree = runIn(loader, "show", "--dir", dir.toString(), CliTestData.ERROR_TRACE, "--tree");
            assertThat(tree.code).isZero();
        }
    }

    private static CliRun runIn(ClassLoader loader, String... args) throws Exception {
        Class<?> main = loader.loadClass("com.jitlogic.zico.app.ZicoMain");
        Method run = main.getMethod("run", String[].class, PrintStream.class, PrintStream.class);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        int code = (int) run.invoke(null, args, new PrintStream(o, true, StandardCharsets.UTF_8),
                new PrintStream(e, true, StandardCharsets.UTF_8));
        return CliRun.ofCaptured(code, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
    }

    /**
     * Loads everything from {@code urls} itself (the parent is the platform loader) except Spring, which is gone.
     * Not hidden: {@value #LOGBACK_SERVICE}, which logback finds as a service of every Boot jar; it starts no
     * context.
     */
    private static final class SpringlessLoader extends URLClassLoader {
        private static final String LOGBACK_SERVICE = "org.springframework.boot.logging.logback.";

        SpringlessLoader(URL[] urls) {
            super(urls, ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("org.springframework.") && !name.startsWith(LOGBACK_SERVICE)) {
                throw new ClassNotFoundException(name + " (hidden)");
            }
            return super.loadClass(name, resolve);
        }
    }
}
