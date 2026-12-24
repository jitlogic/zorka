package com.hazelcast.client.impl.spi.impl;

import java.util.ArrayList;
import java.util.List;

/** The other end of the fake client: keeps what was sent until {@link #answer} delivers the responses. */
public final class Cluster {

    private static final List<ClientInvocation> PENDING = new ArrayList<ClientInvocation>();

    /** Thrown by {@code invoke} before anything is registered (a full call id sequence). */
    public static volatile RuntimeException refuse;
    /** Failure to send: completes the invocation on the calling thread, inside {@code invoke}. */
    public static volatile Throwable unreachable;
    /** Failure response. */
    public static volatile Throwable failure;
    /** Delivers every response twice. */
    public static volatile boolean twice;

    private Cluster() {
    }

    static void send(ClientInvocation invocation) {
        if (refuse != null) {
            throw refuse;
        }
        if (unreachable != null) {
            invocation.completeExceptionally(unreachable);
            return;
        }
        synchronized (PENDING) {
            PENDING.add(invocation);
        }
    }

    /** Delivers the responses of everything pending on another thread, and waits for it. */
    public static void answer() {
        final List<ClientInvocation> sent;
        synchronized (PENDING) {
            sent = new ArrayList<ClientInvocation>(PENDING);
            PENDING.clear();
        }
        Thread io = new Thread("fake-hz-io") {
            @Override
            public void run() {
                for (ClientInvocation i : sent) {
                    for (int n = 0; n < (twice ? 2 : 1); n++) {
                        if (failure != null) {
                            i.completeExceptionally(failure);
                        } else {
                            i.complete(i.answer);
                        }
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
}
