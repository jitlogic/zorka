package com.example.camelapp;

import com.example.http.OuterClient;
import com.example.http.Wire;
import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.impl.engine.CamelInternalProcessor;
import org.apache.camel.impl.engine.DefaultUnitOfWork;
import org.apache.camel.processor.Pipeline;
import org.apache.camel.processor.RoutePipeline;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.support.DefaultExchange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Exchanges sent through routes of the fakes; the tests reach them through {@code TransformingLoader.call} with JDK
 * types only.
 *
 * <p>Steps (comma-separated, in order):</p>
 * <ul>
 *   <li>{@code work}: a method call of about 2 ms;</li>
 *   <li>{@code http}: a sync producer for {@link #HTTP_URI}; {@code http-fail}: it throws {@link SendFailure};</li>
 *   <li>{@code seda}: an async producer called through its sync method; {@code seda-fail}: it puts a
 *       {@link SendFailure} on the exchange;</li>
 *   <li>{@code bad-uri}: a sync producer whose URI has no valid scheme;</li>
 *   <li>{@code wrap}: a producer that sends through the {@code http} one;</li>
 *   <li>{@code pipeline}: a plain {@code Pipeline} (no route) with an {@code http} step;</li>
 *   <li>{@code sub}: a {@code direct:} send of the same exchange to route {@code audit};</li>
 *   <li>{@code thread:<ms>}: the steps left run on another thread, after that many ms;</li>
 *   <li>{@code join}: the steps left run on another thread, which this step waits for;</li>
 *   <li>{@code redelivered:<n>}: the redelivery header a redelivering error handler leaves;</li>
 *   <li>{@code fail}: the exchange gets a {@link RouteFailure};</li>
 *   <li>{@code throw}: an {@link IllegalStateException} out of the route's frame;</li>
 *   <li>{@code hostile}, {@code hostile-uri}, {@code no-endpoint}: sync producers whose {@code getEndpoint()} or
 *       {@code getEndpointUri()} throws, or that have no endpoint.</li>
 * </ul>
 *
 * <p>Flags: {@code mdc} (the nested {@code MDCUnitOfWork}), {@code caller} (the caller owns the unit of work and completes it
 * 30 ms after the route's frame), {@code outer} (inside an outer HTTP client Span of {@code test/http-ext}),
 * {@code template} (sent by a {@code direct:} producer, as a {@code ProducerTemplate} does), {@code hostile} (what only the
 * agent reads of the exchange and the route throws), {@code nulls} (no Camel context, no route id).</p>
 */
public final class CamelScenarios {

    public static final String HTTP_URI = "http://u:p@h:1/x?q=1";

    private CamelScenarios() {
    }

    /** Failure of a route's step. */
    public static class RouteFailure extends Exception {
        public RouteFailure() {
            super("route failed");
        }
    }

    /** Failure of a send. */
    public static class SendFailure extends Exception {
        public SendFailure() {
            super("send failed");
        }
    }

    private static final CamelContext CONTEXT = () -> "camel-1";

    private static Endpoint endpoint(String uri) {
        return () -> uri;
    }

    /** A step that can fail, from a producer's sync call. */
    private static AsyncProcessor send(Producer producer) {
        return step((exchange, callback) -> {
            try {
                producer.process(exchange);
            } catch (Exception e) {
                exchange.setException(e);
            }
            callback.done(true);
        });
    }

    private interface Body {
        void run(Exchange exchange, AsyncCallback callback);
    }

    private static AsyncProcessor step(Body body) {
        return new Step(body);
    }

    private static final class Step implements AsyncProcessor {
        private final Body body;

        Step(Body body) {
            this.body = body;
        }

        @Override
        public void process(Exchange exchange) {
            body.run(exchange, doneSync -> { });
        }

        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            body.run(exchange, callback);
            return false;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void work() {
        sleep(2);
    }

    private static AsyncProcessor step(String name) {
        int colon = name.indexOf(':');
        long n = colon > 0 ? Long.parseLong(name.substring(colon + 1)) : 0;
        switch (colon > 0 ? name.substring(0, colon) : name) {
            case "work":
                return step((exchange, callback) -> {
                    work();
                    callback.done(true);
                });
            case "http":
                return send(new SyncProducer(endpoint(HTTP_URI), null));
            case "http-fail":
                return send(new SyncProducer(endpoint(HTTP_URI), new SendFailure()));
            case "bad-uri":
                return send(new SyncProducer(endpoint("secret/path?token=1:2"), null));
            case "hostile":
                return send(new SyncProducer(null, null) {
                    @Override
                    public Endpoint getEndpoint() {
                        throw new InjectedFault("getEndpoint");
                    }
                });
            case "hostile-uri":
                return send(new SyncProducer(() -> {
                    throw new InjectedFault("getEndpointUri");
                }, null));
            case "no-endpoint":
                return send(new SyncProducer(null, null));
            case "throw":
                return step((exchange, callback) -> {
                    throw new IllegalStateException("thrown by the route");
                });
            case "seda":
                return send(new AsyncStepProducer(endpoint("seda://queue?size=1"), null, null));
            case "seda-fail":
                return send(new AsyncStepProducer(endpoint("seda://queue?size=1"), null, new SendFailure()));
            case "wrap":
                return send(new WrappingProducer(new SyncProducer(endpoint(HTTP_URI), null)));
            case "pipeline":
                return new Pipeline(steps("http"));
            case "sub":
                return new AsyncStepProducer(endpoint("direct://audit"), route("audit", "work", false), null);
            case "thread":
                return step((exchange, callback) -> new Thread(() -> {
                    sleep(n);
                    callback.done(false);
                }, "camel-other").start());
            case "join":
                return step((exchange, callback) -> {
                    Thread t = new Thread(() -> callback.done(false), "camel-other");
                    t.start();
                    try {
                        t.join(10000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            case "redelivered":
                return step((exchange, callback) -> {
                    exchange.getIn().setHeader("CamelRedeliveryCounter", (int) n);
                    callback.done(true);
                });
            case "fail":
                return step((exchange, callback) -> {
                    exchange.setException(new RouteFailure());
                    callback.done(true);
                });
            default:
                throw new IllegalArgumentException(name);
        }
    }

    private static List<AsyncProcessor> steps(String names) {
        List<AsyncProcessor> ret = new ArrayList<AsyncProcessor>();
        for (String s : names.split(",")) {
            ret.add(step(s));
        }
        return ret;
    }

    private static AsyncProcessor route(String id, String steps, boolean mdc) {
        RoutePipeline p = new RoutePipeline(steps(steps));
        p.setRouteId(id);
        return new CamelInternalProcessor(p, mdc);
    }

    /**
     * Sends one exchange through route {@code orders} and waits until it is completed.
     *
     * @param headers headers of the message
     * @return class name of the exchange's exception, or null
     */
    public static String send(String steps, String flags, Map<String, Object> headers) {
        List<String> f = Arrays.asList(flags.split(","));
        boolean nulls = f.contains("nulls");
        boolean hostile = f.contains("hostile");
        Exchange exchange = hostile ? new HostileExchange(CONTEXT) : new DefaultExchange(nulls ? null : CONTEXT);
        for (Map.Entry<String, Object> h : headers.entrySet()) {
            exchange.getIn().setHeader(h.getKey(), h.getValue());
        }
        UnitOfWork caller = f.contains("caller") ? new DefaultUnitOfWork() : null;
        exchange.setUnitOfWork(caller);
        AsyncProcessor route = route(hostile ? RoutePipeline.HOSTILE_ID : nulls ? null : "orders", steps, f.contains("mdc"));
        AsyncProcessor entry = f.contains("template")
            ? new AsyncStepProducer(endpoint("direct://orders"), route, null) : route;
        CountDownLatch done = new CountDownLatch(1);
        if (f.contains("outer")) {
            inOuterSpan(() -> entry.process(exchange, doneSync -> done.countDown()));
        } else {
            entry.process(exchange, doneSync -> done.countDown());
        }
        try {
            if (!done.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("exchange not completed");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (caller != null) {
            sleep(30);
            caller.done(exchange);
        }
        return exchange.getException() != null ? exchange.getException().getClass().getName() : null;
    }

    private static final List<Exchange> PARKED = new ArrayList<Exchange>();

    /** Sends exchanges that never complete through a route, and holds them. */
    public static void park(int count) {
        AsyncProcessor route = new CamelInternalProcessor(new RoutePipeline(
            Collections.singletonList(step((exchange, callback) -> { }))), false);
        for (int i = 0; i < count; i++) {
            Exchange exchange = new DefaultExchange(CONTEXT);
            PARKED.add(exchange);
            route.process(exchange, doneSync -> { });
        }
    }

    /** Runs one step (a send) without any route; {@code outer} as in {@link #send}. */
    public static String stepOnly(String step, String flags) {
        Exchange exchange = new DefaultExchange(CONTEXT);
        Runnable r = () -> step(step).process(exchange, doneSync -> { });
        if (flags.contains("outer")) {
            inOuterSpan(r);
        } else {
            r.run();
        }
        return exchange.getException() != null ? exchange.getException().getClass().getName() : null;
    }

    private static void inOuterSpan(Runnable body) {
        new OuterClient(new Wire() {
            @Override
            public int send(Map<String, String> headers, String url) {
                body.run();
                return 200;
            }
        }).execute(new HashMap<String, String>(), "http://localhost/outer", 1);
    }
}
