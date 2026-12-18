package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.store.files.Compression;
import com.jitlogic.zico.store.files.FilesStore;
import com.jitlogic.zico.store.files.FilesStoreConfig;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A files Store directory for the CLI tests, 7 Spans in this arrival order:
 *
 * <ol>
 * <li>{@code traces1.txt}: one H2 Span of 2020;</li>
 * <li>the distributed Trace {@link #DIST_TRACE}: {@code frontend} http root {@link #DIST_ROOT}, {@code backend} http
 * child {@link #DIST_CHILD} and {@code backend} db grandchild {@link #DIST_DB}, at now − 10 min;</li>
 * <li>the error Span {@link #ERROR_SPAN} (Trace {@link #ERROR_TRACE}) at now − 5 min, {@code backend}; its child
 * {@code Gateway.post} holds a {@code SocketException}.</li>
 * </ol>
 *
 * Times lie relative to now, so {@code --since 1h} selects the last two groups.
 */
final class CliTestData {

    static final String DIST_TRACE = "d15d15d15d15d15dd15d15d15d15d15d";
    static final long DIST_ROOT = 0x0d150001L;
    static final long DIST_CHILD = 0x0d150002L;
    static final long DIST_DB = 0x0d150003L;
    static final String ERROR_TRACE = "e440e440e440e440e440e440e440e440";
    static final long ERROR_SPAN = 0x0e440001L;
    static final String TRACES1_TRACE = Fixtures.TRACES1_TRACE_ID;

    static final int SPAN_COUNT = 1 + 3 + 1;

    private CliTestData() {
    }

    /** Fills {@code dir} (created if missing); returns the instant the recent Spans are relative to. */
    static Instant fill(Path dir) {
        Instant now = Instant.now();
        long mb16 = 16L * 1024 * 1024;
        try (FilesStore store = FilesStore.open(new FilesStoreConfig(dir, mb16, Compression.NONE, mb16, null),
                Clock.systemUTC())) {
            AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                    Clock.systemUTC());
            check(RawDumpReplay.into(sessions, Fixtures.traces1()));
            Map<String, TraceBuilder> tb = new HashMap<>();
            long t = now.minus(Duration.ofMinutes(10)).toEpochMilli();
            add(sessions, tb, "f0f0f0f0", true, span("com.example.web.ShopController", "checkout", "http", t, 420)
                    .traceId(DIST_TRACE).spanId(DIST_ROOT)
                    .attr("component", "http").attr("local.service", "frontend"));
            add(sessions, tb, "b0b0b0b0", true, span("com.example.orders.OrderController", "placeOrder", "http",
                    t + 5, 300).traceId(DIST_TRACE).spanId(DIST_CHILD).parentId(DIST_ROOT)
                    .attr("component", "http").attr("local.service", "backend"));
            add(sessions, tb, "b0b0b0b0", false, span("com.example.orders.OrderRepository", "insert", "db",
                    t + 10, 120).traceId(DIST_TRACE).spanId(DIST_DB).parentId(DIST_CHILD)
                    .attr("component", "db").attr("db.statement", "insert into orders values (?, ?)")
                    .attr("local.service", "backend"));
            long te = now.minus(Duration.ofMinutes(5)).toEpochMilli();
            add(sessions, tb, "b0b0b0b0", false, span("com.example.billing.PaymentService", "charge", "http", te, 1500)
                    .traceId(ERROR_TRACE).spanId(ERROR_SPAN).error()
                    .attr("component", "http").attr("local.service", "backend")
                    .child(Call.of("com.example.billing.Gateway", "post", "()V").at(1_000_000, 1_400_000_000L)
                            .raw((out, sym) -> out.exception(51, sym.applyAsInt("java.net.SocketException"),
                                    "broken pipe", 0, List.of(new int[] {sym.applyAsInt("java.net.Socket"),
                                        sym.applyAsInt("write"), sym.applyAsInt("Socket.java"), 1201}), null)))
                    .rawEnd((out, sym) -> out.exception(50, sym.applyAsInt("java.io.IOException"),
                            "connection reset", 51, List.of(new int[] {sym.applyAsInt("com.example.billing.Gateway"),
                                sym.applyAsInt("post"), sym.applyAsInt("Gateway.java"), 42}), null)));
        }
        return now;
    }

    static final String MULTI_TRACE = "a0a0a0a0a0a0a0a0a0a0a0a0a0a0a0a0";
    static final String ORPHAN_TRACE = "0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b";

    /** A directory with two odd Traces: {@link #MULTI_TRACE} has two root Spans (1 and 2), {@link #ORPHAN_TRACE}
     * only a Span (3) whose parent is not stored. */
    static void fillOdd(Path dir) {
        long mb16 = 16L * 1024 * 1024;
        try (FilesStore store = FilesStore.open(new FilesStoreConfig(dir, mb16, Compression.NONE, mb16, null),
                Clock.systemUTC())) {
            AgentSessions sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)),
                    Clock.systemUTC());
            Map<String, TraceBuilder> tb = new HashMap<>();
            long t = Instant.now().toEpochMilli();
            add(sessions, tb, "c0c0c0c0", true, span("com.example.A", "one", "http", t, 10)
                    .traceId(MULTI_TRACE).spanId(1).attr("component", "http"));
            add(sessions, tb, "c0c0c0c0", false, span("com.example.A", "two", "http", t + 1, 10)
                    .traceId(MULTI_TRACE).spanId(2).attr("component", "http"));
            add(sessions, tb, "c0c0c0c0", false, span("com.example.A", "three", "http", t + 2, 10)
                    .traceId(ORPHAN_TRACE).spanId(3).parentId(0x9999).attr("component", "http"));
        }
    }

    private static Call span(String klass, String method, String type, long tstampMs, long durMs) {
        return Call.of(klass, method, "()V").begin(type, tstampMs).at(0, durMs * 1_000_000L);
    }

    private static void add(AgentSessions sessions, Map<String, TraceBuilder> builders, String session, boolean first,
                            Call call) {
        Submission sub = builders.computeIfAbsent(session, k -> new TraceBuilder(k.hashCode())).encode(call);
        check(RawDumpReplay.into(sessions, sub.entries(session, first)));
    }

    private static void check(List<IngestResult> results) {
        if (!results.get(results.size() - 1).equals(IngestResult.accepted(1))) {
            throw new IllegalStateException("not accepted: " + results);
        }
    }
}
