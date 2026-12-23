package com.jitlogic.zorka.instrument.db.elasticsearch.fake;

import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The scripted server behind the low-level client fakes, and what they handed the Apache fakes. Loaded by the test
 * class loader, so the test and the instrumented fakes share it.
 */
public final class Wire {

    /** What the server answers the next requests. */
    public static final class Answer {
        public int status = 200;
        /** {@code X-Found-Handling-Cluster}; null: no header. */
        public String cluster;
        /** The decoded response object (a {@code BulkResponse}, ...). */
        public Object body;
        /** The request fails in the client, before or without a response. */
        public Exception failure;
        /** With a status of 400 or more: the low-level client throws {@code ResponseException}. */
        public boolean responseException;
        /** With a status of 400 or more: the Java client throws {@code ElasticsearchException}. */
        public boolean esError;
        /** An async request fails in {@code performRequestAsync} itself: {@code onFailure} on the caller's thread. */
        public boolean failInCaller;
        /** Async: the first attempts fail and are retried from the callback. */
        public int retries;
    }

    public static volatile Answer answer = new Answer();

    /** Async attempts awaiting their answer: each run is what the client's I/O thread does. */
    public static final ConcurrentLinkedQueue<Runnable> PENDING = new ConcurrentLinkedQueue<Runnable>();

    /** Every request handed to an Apache async client fake (HC4 {@link HcRequest} or HC5 {@code Hc5Request}). */
    public static final List<ApacheFakes.Message> SENT = new ArrayList<ApacheFakes.Message>();

    private Wire() {
    }

    public static void reset() {
        answer = new Answer();
        PENDING.clear();
        synchronized (SENT) {
            SENT.clear();
        }
    }

    public static void sent(ApacheFakes.Message request) {
        synchronized (SENT) {
            SENT.add(request);
        }
    }

    /** Runs the pending attempts, and those they start, on another thread. */
    public static void complete() {
        complete(() -> {
        });
    }

    /** {@link #complete()}, then {@code afterwards} on that same thread. */
    public static void complete(Runnable afterwards) {
        Thread io = new Thread(() -> {
            for (Runnable r = PENDING.poll(); r != null; r = PENDING.poll()) {
                r.run();
            }
            afterwards.run();
        }, "es-io");
        final Throwable[] failed = new Throwable[1];
        io.setUncaughtExceptionHandler((t, e) -> failed[0] = e);
        io.start();
        try {
            io.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (failed[0] != null) {
            throw new AssertionError(failed[0]);
        }
    }

    /** An HttpAsyncClient 4.x request as the low-level client builds it. */
    public static final class HcRequest extends ApacheFakes.Hc4Request implements org.apache.http.HttpRequest {
        public HcRequest(String method, String uri) {
            super(method, uri);
        }

        @Override
        public void addHeader(String name, String value) {
            super.addHeader(name, value);
        }
    }
}
