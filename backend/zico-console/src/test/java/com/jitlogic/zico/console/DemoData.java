package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared test data of the JSON API and the console: {@value #SPAN_COUNT} Spans, added in this order (arrival order
 * equals time order, so newest first is also latest {@code tstamp} first):
 *
 * <ol>
 * <li>{@code traces1.txt} (one H2 Span of 2020, {@code component=db}, {@code local.service=audit});</li>
 * <li>{@value #FILLER_COUNT} filler Spans, one Trace each, from {@link #T0} every 30 s; {@code component} cycles over
 * {@link #COMPONENTS} (the 14 built-in Trace Types and 3 others), {@code local.service} alternates between
 * {@code frontend} and {@code backend}, every 20th is in error;</li>
 * <li>the Call Tree Span {@link #TREE_SPAN} (Trace {@link #TREE_TRACE}, a {@code spring} Root Span of 1000 ms,
 * {@code backend}, 10 s before {@link #SPECIALS}): a 60+ % chain 7 levels deep ({@code OrderService.process} down to
 * {@code Disk.seek}), {@code AuditService.record} at 30 % with attributes and 10 calls of {@code Audit.line} at
 * 0.3 % each, {@code Disk.fetch} at 3 % with children at 1.5 % and 0.4 %, and a {@code SQLException} caused by a
 * {@code SocketException} (held by {@code Shard.read} and {@code Disk.seek}) which put those two Method Calls in
 * error; the Span itself is not in error;</li>
 * <li>the distributed Trace {@link #DIST_TRACE} of 4 Spans over Agent Sessions {@code frontend} and
 * {@code backend}: {@code frontend} http root {@link #DIST_ROOT_SPAN} → {@code backend} http child
 * {@link #DIST_CHILD_SPAN} → {@code backend} db grandchild {@link #DIST_DB_SPAN}, plus a second {@code backend}
 * http child {@link #DIST_CHILD2_SPAN};</li>
 * <li>the error Span {@link #ERROR_SPAN} (Trace {@link #ERROR_TRACE}): its child {@code Gateway.post} holds a
 * {@code SocketException}, the root an {@code IOException} caused by it (the Span's own exception);</li>
 * <li>a {@code spring} Span, a {@code job} Span and a Span without {@code component}.</li>
 * </ol>
 */
public final class DemoData {

    public static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    public static final int FILLER_COUNT = 120;
    public static final int SPAN_COUNT = 1 + FILLER_COUNT + 1 + 4 + 1 + 3;

    /** The 14 Trace Types in {@code TraceTypes.ALL} order, then names without an icon (the old {@code amqp}, {@code jms}). */
    public static final List<String> COMPONENTS = List.of("http", "db", "messaging", "rpc", "graphql", "websocket",
            "job", "async", "integration", "mail", "startup", "spring", "breaker", "app", "amqp", "jms", "kafka");

    public static final String DIST_TRACE = "d15d15d15d15d15dd15d15d15d15d15d";
    public static final long DIST_ROOT_SPAN = 0x0d150001L;
    public static final long DIST_CHILD_SPAN = 0x0d150002L;
    public static final long DIST_DB_SPAN = 0x0d150003L;
    public static final long DIST_CHILD2_SPAN = 0x0d150004L;

    public static final String ERROR_TRACE = "e440e440e440e440e440e440e440e440";
    public static final long ERROR_SPAN = 0x0e440001L;

    public static final String TREE_TRACE = "7ee07ee07ee07ee07ee07ee07ee07ee0";
    public static final long TREE_SPAN = 0x07ee0001L;

    public static final String SPRING_TRACE = "5b1165b1165b1165b1165b1165b1165b";
    public static final String JOB_TRACE = "70b070b070b070b070b070b070b070b0";
    public static final String PLAIN_TRACE = "91a1491a1491a1491a1491a1491a1491";

    /** Agent Session IDs (hex, as the agent sends them) of the services {@code frontend} and {@code backend}. */
    public static final String FRONTEND = "f0f0f0f0";
    public static final String BACKEND = "b0b0b0b0";

    /** Start of the distributed Trace, 1 h after {@link #T0}; the remaining Spans follow at 1 s steps. */
    public static final Instant SPECIALS = T0.plusSeconds(3600);

    private final AgentSessions sessions;
    private final Map<String, TraceBuilder> builders = new HashMap<>();
    private final Set<String> started = new HashSet<>();

    private DemoData(AgentSessions sessions) {
        this.sessions = sessions;
    }

    /** Ingests the whole set through {@code sessions}. */
    public static void load(AgentSessions sessions) {
        DemoData d = new DemoData(sessions);
        check("traces1", RawDumpReplay.into(sessions, Fixtures.traces1()));
        for (int i = 0; i < FILLER_COUNT; i++) {
            d.add(i % 2 == 0 ? FRONTEND : BACKEND, d.filler(i));
        }
        d.add(BACKEND, treeSpan(SPECIALS.toEpochMilli() - 10_000));
        long t = SPECIALS.toEpochMilli();
        d.add(FRONTEND, span("com.example.web.ShopController", "checkout", "http", t, 420)
                .traceId(DIST_TRACE).spanId(DIST_ROOT_SPAN)
                .attr("component", "http").attr("url.path", "/shop/checkout").attr("local.service", "frontend"));
        d.add(BACKEND, span("com.example.orders.OrderController", "placeOrder", "http", t + 5, 300)
                .traceId(DIST_TRACE).spanId(DIST_CHILD_SPAN).parentId(DIST_ROOT_SPAN)
                .attr("component", "http").attr("url.path", "/orders").attr("local.service", "backend"));
        d.add(BACKEND, span("com.example.orders.OrderRepository", "insert", "db", t + 10, 120)
                .traceId(DIST_TRACE).spanId(DIST_DB_SPAN).parentId(DIST_CHILD_SPAN)
                .attr("component", "db").attr("db.query.text", "insert into orders values (?, ?)")
                .attr("local.service", "backend"));
        d.add(BACKEND, span("com.example.orders.StockController", "reserve", "http", t + 320, 60)
                .traceId(DIST_TRACE).spanId(DIST_CHILD2_SPAN).parentId(DIST_ROOT_SPAN)
                .attr("component", "http").attr("url.path", "/stock/reserve").attr("local.service", "backend"));

        d.add(BACKEND, span("com.example.billing.PaymentService", "charge", "http", t + 1000, 1500)
                .traceId(ERROR_TRACE).spanId(ERROR_SPAN).error()
                .attr("component", "http").attr("url.path", "/billing/charge").attr("local.service", "backend")
                .child(Call.of("com.example.billing.Gateway", "post", "()V").at(1_000_000, 1_400_000_000L)
                        .raw((out, sym) -> out.exception(51, sym.applyAsInt("java.net.SocketException"),
                                "broken pipe", 0,
                                List.of(new int[] {sym.applyAsInt("java.net.Socket"), sym.applyAsInt("write"),
                                    sym.applyAsInt("Socket.java"), 1201}), null)))
                .rawEnd((out, sym) -> out.exception(50, sym.applyAsInt("java.io.IOException"), "connection reset",
                        51, List.of(new int[] {sym.applyAsInt("com.example.billing.Gateway"), sym.applyAsInt("post"),
                            sym.applyAsInt("Gateway.java"), 42}), null)));

        d.add(BACKEND, span("com.example.web.OrderController", "list", "spring", t + 2000, 35)
                .traceId(SPRING_TRACE).attr("component", "spring").attr("code.function.name", "GET /orders")
                .attr("local.service", "backend"));
        d.add(BACKEND, span("com.example.jobs.ReportJob", "run", "job", t + 3000, 2500)
                .traceId(JOB_TRACE).attr("component", "job").attr("job.name", "ReportJob.run")
                .attr("local.service", "backend"));
        d.add(FRONTEND, span("com.example.web.HealthCheck", "ping", "http", t + 4000, 1)
                .traceId(PLAIN_TRACE).attr("local.service", "frontend"));
    }

    /** A stored Span as the console shows it with the default settings, for tests of {@code zico-app}. */
    public static SpanView view(TraceStore store, String traceId, long spanId) {
        return new SpanViews(new UiSettings(null, null, null), store).of(store.get(traceId, spanId).orElseThrow());
    }

    private static final long MS = 1_000_000L;

    /** The Span {@link #TREE_SPAN}; see the class comment for its shape. */
    private static Call treeSpan(long tstampMs) {
        Call audit = Call.of("com.example.tree.AuditService", "record", "()V").at(660 * MS, 300 * MS)
                .attr("audit.user", "alice").attr("audit.action", "checkout");
        for (int i = 0; i < 10; i++) {
            audit.child(Call.of("com.example.tree.Audit", "line", "()V").at(i * 4 * MS, 3 * MS));
        }
        Call fetch = Call.of("com.example.tree.Disk", "fetch", "()V").at(10 * MS, 30 * MS)
                .child(Call.of("com.example.tree.Buffer", "fill", "()V").at(MS, 15 * MS)
                        .child(Call.of("com.example.tree.Buffer", "zero", "()V").at(MS, 4 * MS)));
        Call seek = Call.of("com.example.tree.Disk", "seek", "()V").at(MS, 605 * MS)
                .raw((out, sym) -> out.exception(51, sym.applyAsInt("java.net.SocketException"), "connection reset",
                        0, List.of(new int[] {sym.applyAsInt("java.net.Socket"), sym.applyAsInt("read"),
                            sym.applyAsInt("Socket.java"), 1180}), null))
                .child(fetch);
        Call shard = Call.of("com.example.tree.Shard", "read", "()V").at(MS, 610 * MS)
                .child(seek)
                .rawEnd((out, sym) -> out.exception(50, sym.applyAsInt("java.sql.SQLException"), "shard read failed",
                        51, List.of(new int[] {sym.applyAsInt("com.example.tree.Shard"), sym.applyAsInt("read"),
                            sym.applyAsInt("Shard.java"), 88}), null));
        Call chain = shard;
        String[][] above = {{"Index", "find"}, {"Catalog", "lookup"}, {"PriceEngine", "price"},
            {"OrderService", "process"}};
        long ms = 620;
        for (String[] c : above) {
            chain = Call.of("com.example.tree." + c[0], c[1], "()V").at(MS, ms * MS).child(chain);
            ms += 10;
        }
        return span("com.example.tree.TreeController", "handle", "spring", tstampMs, 1000)
                .traceId(TREE_TRACE).spanId(TREE_SPAN)
                .attr("component", "spring").attr("code.function.name", "GET /tree").attr("local.service", "backend")
                .child(chain, audit);
    }

    private Call filler(int i) {
        String component = COMPONENTS.get(i % COMPONENTS.size());
        long durMs = 1 + (i * 37L) % 2000;
        Call c = span("com.example.filler.Service" + (i % 7), "op" + i, component,
                T0.toEpochMilli() + i * 30_000L, durMs)
                .attr("component", component)
                .attr("local.service", i % 2 == 0 ? "frontend" : "backend")
                .attr("call.method", "Service" + (i % 7) + ".op" + i);
        if ("app".equals(component)) {
            c.attr("app.operation", "operation " + i);
        }
        if (i % 20 == 19) {
            c.error();
        }
        return c;
    }

    private static Call span(String klass, String method, String traceType, long tstampMs, long durMs) {
        return Call.of(klass, method, "()V").begin(traceType, tstampMs).at(0, durMs * 1_000_000L);
    }

    private void add(String sessionId, Call call) {
        TraceBuilder tb = builders.computeIfAbsent(sessionId, k -> new TraceBuilder(sessionId.hashCode()));
        Submission sub = tb.encode(call);
        check(sessionId, RawDumpReplay.into(sessions, sub.entries(sessionId, started.add(sessionId))));
    }

    private static void check(String what, List<IngestResult> results) {
        if (!results.get(results.size() - 1).equals(IngestResult.accepted(1))) {
            throw new IllegalStateException("not accepted: " + what + " " + new ArrayList<>(results));
        }
    }
}
