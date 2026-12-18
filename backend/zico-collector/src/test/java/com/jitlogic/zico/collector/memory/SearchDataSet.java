package com.jitlogic.zico.collector.memory;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 24 Spans of two services ({@code orders}, {@code billing}; two Agent Sessions) plus a distributed Trace of 3 Spans
 * ({@code d1} → {@code d2} → {@code d3}, across both Sessions), added in the order of {@link #NAMES}. Every Span has a unique
 * name (and Span id), so tests state expected results as names; Trace and Span ids come from the
 * {@link Submission}s, not from the store.
 *
 * <pre>
 * name  min  dur ms  notes (methods: o03 PlaceOrderBatch, o01 placeOrder, b09 INVOICEREPORT, ...)
 * o01     0     50   customer=alice region=eu
 * o02    10      1   customer=bob   region=eu
 * o03    20   2000   customer=bob   region=us          error
 * o04    30    100   customer=alice region=us          (exactly 100 ms)
 * o05    40    250   Reason=Fraud                      error
 * o06    50     75   customer=carol region=eu          (negative Span id)
 * o07    60     20   customer=alice region=eu          (tstamp exactly 60 min)
 * o08    75    300   customer=dave  region=us
 * o09    90     10   customer=alice region=us          (tstamp exactly 90 min)
 * o10   100    900   -                                 trace type jms
 * o11   110   1500   region=eu
 * o12   119      2   -
 * b01     5     40   customer=alice currency=EUR
 * b02    15    120   customer=bob   currency=usd
 * b03    35    800   customer=carol currency=EUR
 * b04    45   1200   customer=dave  currency=USD        error
 * b05    65    500   currency=EUR
 * b06    80   2000   -
 * b07    95      5   customer=alice currency=EUR
 * b08   105     60   region=eu
 * b09   112     33   -                                 method INVOICEREPORT (upper case)
 * d1     22    600   orders root of the distributed Trace
 * d2     23    300   billing, parent d1                error
 * d3     24     50   orders, parent d2
 * </pre>
 */
final class SearchDataSet {

    static final long T0 = 1_700_000_000_000L;
    static final String ORDERS_CLASS = "com.example.orders.OrderService";
    static final String BILLING_CLASS = "com.example.billing.InvoiceService";
    static final String ORDERS = "a1";
    static final String BILLING = "b2";
    static final String DISTRIBUTED_TRACE_ID = "d1d1d1d1d1d1d1d1d2d2d2d2d2d2d2d2";

    /** Add order. */
    static final List<String> NAMES = List.of(
            "o01", "o02", "o03", "o04", "o05", "o06", "o07", "o08", "o09", "o10", "o11", "o12",
            "b01", "b02", "b03", "b04", "b05", "b06", "b07", "b08", "b09", "d1", "d2", "d3");

    private final Map<String, String> traceIds = new HashMap<>();
    private final Map<String, Long> spanIds = new HashMap<>();
    private final Map<Long, String> nameOf = new HashMap<>();
    private final Map<String, TraceBuilder> builders = new HashMap<>();
    private final Set<String> started = new HashSet<>();
    private final AgentSessions sessions;
    private long nextSpanId = 0x1000;

    private SearchDataSet(TraceStore store) {
        sessions = new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
    }

    static SearchDataSet load(TraceStore store) {
        SearchDataSet d = new SearchDataSet(store);
        d.add(ORDERS, "o01", d.orders("o01", "placeOrder", 0, 50, "customer", "alice", "region", "eu"));
        d.add(ORDERS, "o02", d.orders("o02", "cancelOrder", 10, 1, "customer", "bob", "region", "eu"));
        d.add(ORDERS, "o03", d.orders("o03", "PlaceOrderBatch", 20, 2000, "customer", "bob", "region", "us").error());
        d.add(ORDERS, "o04", d.orders("o04", "listOrders", 30, 100, "customer", "alice", "region", "us"));
        d.add(ORDERS, "o05", d.orders("o05", "refund", 40, 250, "Reason", "Fraud").error());
        d.add(ORDERS, "o06", d.orders("o06", "shipOrder", 50, 75, "customer", "carol", "region", "eu").spanId(-0x0fff_ffff_ffff_ff06L));
        d.add(ORDERS, "o07", d.orders("o07", "trackOrder", 60, 20, "customer", "alice", "region", "eu"));
        d.add(ORDERS, "o08", d.orders("o08", "archiveOrders", 75, 300, "customer", "dave", "region", "us"));
        d.add(ORDERS, "o09", d.orders("o09", "auditOrder", 90, 10, "customer", "alice", "region", "us"));
        d.add(ORDERS, "o10", d.orders("o10", "exportOrders", 100, 900).begin("jms", T0 + 100 * 60_000L));
        d.add(ORDERS, "o11", d.orders("o11", "syncInventory", 110, 1500, "region", "eu"));
        d.add(ORDERS, "o12", d.orders("o12", "healthCheck", 119, 2));
        d.add(BILLING, "b01", d.billing("b01", "createInvoice", 5, 40, "customer", "alice", "currency", "EUR"));
        d.add(BILLING, "b02", d.billing("b02", "sendInvoice", 15, 120, "customer", "bob", "currency", "usd"));
        d.add(BILLING, "b03", d.billing("b03", "chargeCard", 35, 800, "customer", "carol", "currency", "EUR"));
        d.add(BILLING, "b04", d.billing("b04", "refundCard", 45, 1200, "customer", "dave", "currency", "USD").error());
        d.add(BILLING, "b05", d.billing("b05", "reconcile", 65, 500, "currency", "EUR"));
        d.add(BILLING, "b06", d.billing("b06", "closeMonth", 80, 2000));
        d.add(BILLING, "b07", d.billing("b07", "voidInvoice", 95, 5, "customer", "alice", "currency", "EUR"));
        d.add(BILLING, "b08", d.billing("b08", "payout", 105, 60, "region", "eu"));
        d.add(BILLING, "b09", d.billing("b09", "INVOICEREPORT", 112, 33));
        d.add(ORDERS, "d1", d.orders("d1", "checkout", 22, 600).traceId(DISTRIBUTED_TRACE_ID).spanId(0x100));
        d.add(BILLING, "d2", d.billing("d2", "invoiceCheckout", 23, 300).parentId(0x100).spanId(0x200).traceId(DISTRIBUTED_TRACE_ID)
                .error());
        d.add(ORDERS, "d3", d.orders("d3", "notifyCustomer", 24, 50).parentId(0x200).spanId(0x300).traceId(DISTRIBUTED_TRACE_ID));
        return d;
    }

    private Call orders(String name, String method, int minute, long durMs, String... attrs) {
        return span(ORDERS_CLASS, "orders", method, minute, durMs, attrs);
    }

    private Call billing(String name, String method, int minute, long durMs, String... attrs) {
        return span(BILLING_CLASS, "billing", method, minute, durMs, attrs);
    }

    private Call span(String klass, String service, String method, int minute, long durMs, String[] attrs) {
        Call c = Call.of(klass, method, "()V").spanId(nextSpanId++).begin("http", T0 + minute * 60_000L).at(0, durMs * 1_000_000L)
                .attr("local.service", service);
        for (int i = 0; i < attrs.length; i += 2) {
            c.attr(attrs[i], attrs[i + 1]);
        }
        return c;
    }

    private void add(String sessionId, String name, Call call) {
        TraceBuilder tb = builders.computeIfAbsent(sessionId, k -> new TraceBuilder(sessionId.hashCode()));
        Submission sub = tb.encode(call);
        List<IngestResult> r = RawDumpReplay.into(sessions, sub.entries(sessionId, started.add(sessionId)));
        if (!r.get(r.size() - 1).equals(IngestResult.accepted(1))) {
            throw new IllegalStateException("not accepted: " + name + " " + r);
        }
        traceIds.put(name, sub.traceId());
        spanIds.put(name, sub.spanIds().get(0));
        nameOf.put(sub.spanIds().get(0), name);
    }

    String traceId(String name) {
        return traceIds.get(name);
    }

    long spanId(String name) {
        return spanIds.get(name);
    }

    /** The names of a page's Spans, in page order. */
    List<String> names(SpanPage page) {
        return page.spans().stream().map(s -> nameOf.get(s.spanId())).toList();
    }
}
