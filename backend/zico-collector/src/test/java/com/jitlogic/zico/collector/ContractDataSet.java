package com.jitlogic.zico.collector;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.TraceBuilder;
import com.jitlogic.zico.testkit.TraceFlags;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The data set of {@link TraceStoreContractTest}: Raw Dump entries of {@code traces1.txt} followed by 12 Spans over 5
 * Traces from two Agent Sessions ({@code local.service} {@code frontend} and {@code backend}), one Span per
 * submission, so Spans arrive in ascending, distinct {@code tstamp} order (traces1 is from 2020).
 *
 * <pre>
 * trace  min  dur ms  service   Span (class.method)                 notes
 * T1       0    800   frontend  OrderController.checkout             distributed root, spanId 0x1001
 * T1       1    300   backend   InventoryService.reserve             parent 0x1001; error by flag 0x1000
 * T1       2     50   frontend  NotificationClient.notify            parent 0x1002
 * T2      30   2000   frontend  ProductController.search             customer=alice
 * T2      31    150   frontend  SearchClient.query                   component=elastic
 * T3      60    450   backend   PaymentService.charge                error by an exception on its root call
 * T3      61    120   backend   CardGateway.authorize                customer=bob
 * T3      62     15   backend   FraudCheck.score                     no component attribute
 * T4      90   1200   frontend  ReportJob.run                        type batch; exception in a nested call only
 * T4      95      5   frontend  ReportJob.export                     type batch
 * T5     150      1   backend   HealthController.ping
 * T5     179     25   backend   AuditLog.write                       component=db
 * </pre>
 */
public final class ContractDataSet {

    /** Base time of the built Spans: 2026-01-01T00:00:00Z. */
    public static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");
    /** T1: 3 Spans from {@code frontend} and {@code backend}. */
    public static final String DISTRIBUTED_TRACE_ID = "c0ffee00c0ffee00c0ffee00c0ffee01";
    /** Number of Spans in {@link #entries()}. */
    public static final int SPAN_COUNT = 13;

    static final String FRONTEND = "f1";
    static final String BACKEND = "b2";

    private ContractDataSet() {
    }

    /** Fresh entries on every call; replay them into one {@link AgentSessions}. */
    public static List<RawDumpEntry> entries() {
        Sessions s = new Sessions();
        List<RawDumpEntry> out = new ArrayList<>(Fixtures.traces1());

        String t2 = "a2a2a2a2a2a2a2a2a2a2a2a2a2a2a2a2";
        String t3 = "a3a3a3a3a3a3a3a3a3a3a3a3a3a3a3a3";
        String t4 = "a4a4a4a4a4a4a4a4a4a4a4a4a4a4a4a4";
        String t5 = "a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5a5";

        s.add(out, FRONTEND, span("com.example.shop.OrderController", "checkout", "http", 0, 800)
                .traceId(DISTRIBUTED_TRACE_ID).spanId(0x1001).attr("component", "http").attr("http.method", "POST")
                .child(Call.of("com.example.shop.OrderDao", "save", "()V").at(100_000_000L, 200_000_000L)));
        s.add(out, BACKEND, span("com.example.stock.InventoryService", "reserve", "http", 1, 300)
                .traceId(DISTRIBUTED_TRACE_ID).spanId(0x1002).parentId(0x1001).attr("component", "http").error());
        s.add(out, FRONTEND, span("com.example.shop.NotificationClient", "notify", "http", 2, 50)
                .traceId(DISTRIBUTED_TRACE_ID).spanId(0x1003).parentId(0x1002).attr("component", "http"));

        s.add(out, FRONTEND, span("com.example.shop.ProductController", "search", "http", 30, 2000)
                .traceId(t2).spanId(0x2001).attr("component", "http").attr("customer", "alice")
                .child(Call.of("com.example.shop.Cache", "get", "()V").at(1_000_000L, 2_000_000L),
                        Call.of("com.example.shop.Cache", "get", "()V").at(5_000_000L, 4_000_000L)));
        s.add(out, FRONTEND, span("com.example.shop.SearchClient", "query", "http", 31, 150)
                .traceId(t2).spanId(0x2002).parentId(0x2001).attr("component", "elastic"));

        s.add(out, BACKEND, span("com.example.pay.PaymentService", "charge", "http", 60, 450)
                .traceId(t3).spanId(-0x3001L).attr("component", "http").attr("customer", "bob")
                .flags(TraceFlags.DEFAULT)
                .exception(ExceptionSpec.of("java.lang.IllegalStateException", "card declined")
                        .frame("com.example.pay.PaymentService", "charge", "PaymentService.java", 42)));
        s.add(out, BACKEND, span("com.example.pay.CardGateway", "authorize", "http", 61, 120)
                .traceId(t3).spanId(0x3002).parentId(-0x3001L).attr("component", "http").attr("customer", "bob"));
        s.add(out, BACKEND, span("com.example.pay.FraudCheck", "score", "http", 62, 15)
                .traceId(t3).spanId(0x3003).parentId(-0x3001L).attr("rule", "velocity"));

        s.add(out, FRONTEND, span("com.example.report.ReportJob", "run", "batch", 90, 1200)
                .traceId(t4).spanId(0x4001).attr("component", "scheduler")
                .child(Call.of("com.example.report.ReportDao", "load", "()V").at(10_000_000L, 300_000_000L)
                        .exception(ExceptionSpec.of("java.sql.SQLTimeoutException", null)
                                .frame("com.example.report.ReportDao", "load", "ReportDao.java", 17))));
        s.add(out, FRONTEND, span("com.example.report.ReportJob", "export", "batch", 95, 5)
                .traceId(t4).spanId(0x4002).parentId(0x4001).attr("component", "scheduler"));

        s.add(out, BACKEND, span("com.example.ops.HealthController", "ping", "http", 150, 1)
                .traceId(t5).spanId(0x5001).attr("component", "http"));
        s.add(out, BACKEND, span("com.example.ops.AuditLog", "write", "http", 179, 25)
                .traceId(t5).spanId(0x5002).parentId(0x5001).attr("component", "db"));
        return out;
    }

    private static Call span(String klass, String method, String type, int minute, long durMs) {
        return Call.of(klass, method, "()V").begin(type, BASE.toEpochMilli() + minute * 60_000L)
                .at(0, durMs * 1_000_000L);
    }

    /** Two Agent Sessions; service attribute by session. */
    private static final class Sessions {
        private final TraceBuilder frontend = new TraceBuilder(11);
        private final TraceBuilder backend = new TraceBuilder(22);
        private boolean frontendStarted;
        private boolean backendStarted;

        void add(List<RawDumpEntry> out, String session, Call c) {
            boolean front = session.equals(FRONTEND);
            c.attr("local.service", front ? "frontend" : "backend");
            TraceBuilder tb = front ? frontend : backend;
            boolean reset = front ? !frontendStarted : !backendStarted;
            if (front) {
                frontendStarted = true;
            } else {
                backendStarted = true;
            }
            out.addAll(tb.encode(c).entries(session, reset));
        }
    }
}
