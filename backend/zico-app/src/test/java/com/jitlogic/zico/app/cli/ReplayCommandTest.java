package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.RawDumpWriter;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplayCommandTest {

    @TempDir
    Path tmp;

    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(202);
    private final List<String> uris = new CopyOnWriteArrayList<>();
    private String url;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            ex.getRequestBody().readAllBytes();
            uris.add(ex.getRequestURI().getPath());
            ex.sendResponseHeaders(status.get(), -1);
            ex.close();
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private Path dump(List<RawDumpEntry> entries) throws IOException {
        Path f = tmp.resolve("dump.jsonl");
        Files.deleteIfExists(f);
        try (RawDumpWriter w = new RawDumpWriter(f)) {
            entries.forEach(w::write);
        }
        return f;
    }

    @Test
    void acceptedEntriesExitZero() throws IOException {
        CliRun r = CliRun.of("replay", dump(Fixtures.traces1()).toString(), "--url", url);
        assertThat(r.code).isZero();
        assertThat(r.out.strip()).isEqualTo("{\"sent\":2,\"accepted\":2,\"unauthorized\":0,\"failed\":0}");
        assertThat(r.err).isEmpty();
        assertThat(uris).hasSize(2).allSatisfy(u -> assertThat(u).contains("/submit/"));
    }

    @Test
    void serverErrorsExitTwo() throws IOException {
        status.set(500);
        CliRun r = CliRun.of("replay", dump(Fixtures.traces1()).toString(), "--url", url);
        assertThat(r.code).isEqualTo(2);
        assertThat(r.out.strip()).isEqualTo("{\"sent\":2,\"accepted\":0,\"unauthorized\":0,\"failed\":2}");
    }

    @Test
    void unauthorizedIsCountedSeparately() throws IOException {
        status.set(401);
        CliRun r = CliRun.of("replay", dump(Fixtures.traces1()).toString(), "--url", url);
        assertThat(r.code).isEqualTo(2);
        assertThat(r.out.strip()).isEqualTo("{\"sent\":2,\"accepted\":0,\"unauthorized\":2,\"failed\":0}");
    }

    @Test
    void connectionErrorsAreCountedPerEntry() throws IOException {
        int port = server.getAddress().getPort();
        server.stop(0);
        CliRun r = CliRun.of("replay", dump(Fixtures.traces1()).toString(), "--url", "http://127.0.0.1:" + port);
        assertThat(r.code).isEqualTo(2);
        assertThat(r.out.strip()).isEqualTo("{\"sent\":2,\"accepted\":0,\"unauthorized\":0,\"failed\":2}");
    }

    @Test
    void emptyDumpExitsOne() throws IOException {
        Path empty = Files.writeString(tmp.resolve("empty.jsonl"), "");
        CliRun r = CliRun.of("replay", empty.toString(), "--url", url);
        assertThat(r.code).isEqualTo(1);
        assertThat(r.out.strip()).isEqualTo("{\"sent\":0,\"accepted\":0,\"unauthorized\":0,\"failed\":0}");
        assertThat(uris).isEmpty();
    }

    @Test
    void badFileOrUrlExitsTwo() throws IOException {
        CliRun missing = CliRun.of("replay", tmp.resolve("nope.jsonl").toString(), "--url", url);
        assertThat(missing.code).isEqualTo(2);
        assertThat(missing.out).isEmpty();
        assertThat(missing.err).startsWith("zico: ");
        Path bad = Files.writeString(tmp.resolve("bad.jsonl"), "not json\n");
        CliRun garbage = CliRun.of("replay", bad.toString(), "--url", url);
        assertThat(garbage.code).isEqualTo(2);
        assertThat(garbage.err).contains("line 1");
        CliRun badUrl = CliRun.of("replay", dump(Fixtures.traces1()).toString(), "--url", "not a url");
        assertThat(badUrl.code).isEqualTo(2);
        assertThat(CliRun.of("replay").code).isEqualTo(2);
    }
}
