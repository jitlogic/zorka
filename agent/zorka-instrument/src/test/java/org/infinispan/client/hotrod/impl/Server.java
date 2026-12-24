package org.infinispan.client.hotrod.impl;

import java.util.ArrayList;
import java.util.List;

/** The other end of the fake client: keeps the requests until {@link #answer} delivers the responses. */
public final class Server {

    /** One request waiting for its response. */
    public interface Response {
        /** @param failure null for a successful response */
        void deliver(Throwable failure);
    }

    private static final List<Response> PENDING = new ArrayList<Response>();

    /** Thrown by the cache before it creates the operation of a request. */
    public static volatile RuntimeException refuse;
    /** Every response fails with this. */
    public static volatile Throwable failure;
    /** The next response fails with this. */
    public static volatile Throwable failureOnce;
    /** Every request times out in the client, with key and value in the message, as the real one. */
    public static volatile boolean timeout;
    /** Delivers every response twice. */
    public static volatile boolean twice;
    /** A versioned write answers "modified concurrently" that many times. */
    public static volatile int conflicts;
    /** Requests sent. */
    public static volatile int requests;

    private Server() {
    }

    public static void receive(Response response) {
        synchronized (PENDING) {
            requests++;
            PENDING.add(response);
        }
    }

    /** Delivers the responses of what is pending now on another thread, and waits for it. */
    public static void answer() {
        final List<Response> sent;
        synchronized (PENDING) {
            sent = new ArrayList<Response>(PENDING);
            PENDING.clear();
        }
        Thread io = new Thread("fake-hotrod-io") {
            @Override
            public void run() {
                for (Response r : sent) {
                    Throwable once = failureOnce;
                    failureOnce = null;
                    r.deliver(once != null ? once : failure);
                    if (twice) {
                        r.deliver(failure);
                    }
                }
            }
        };
        io.start();
        try {
            io.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Answers until the future is done: a two-step operation sends its second request from the response. */
    public static void answerUntilDone(java.util.concurrent.Future<?> future) {
        for (int i = 0; i < 100 && !future.isDone(); i++) {
            answer();
        }
    }
}
