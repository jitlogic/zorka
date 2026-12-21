package com.rabbitmq.stream.impl;

import com.rabbitmq.stream.ConfirmationHandler;
import com.rabbitmq.stream.ConfirmationStatus;
import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Producer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * A producer of one stream: {@code send} (public, the {@code Producer} method) encodes on the calling thread and
 * calls the private {@code doSend}, which queues the message and its handler; {@link #complete} runs the
 * completion path the client's Netty thread runs: {@code new ConfirmationStatus(message, confirmed, code)}, then the
 * application's handler.
 */
public class StreamProducer implements Producer {

    private final String stream;
    private final List<Object[]> pending = new ArrayList<Object[]>();
    private final ExecutorService netty = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "stream-netty");
        t.setDaemon(true);
        return t;
    });

    /** When set, {@code send} throws it before queuing (a closed producer). */
    public volatile RuntimeException sendFailure;

    public StreamProducer(String stream) {
        this.stream = stream;
    }

    @Override
    public void send(Message message, ConfirmationHandler confirmationHandler) {
        if (sendFailure != null) {
            throw sendFailure;
        }
        doSend(message, confirmationHandler);
    }

    private void doSend(Message message, ConfirmationHandler confirmationHandler) {
        synchronized (pending) {
            pending.add(new Object[]{message, confirmationHandler});
        }
    }

    /** The messages queued and not completed yet. */
    public List<Object> queued() {
        List<Object> l = new ArrayList<Object>();
        synchronized (pending) {
            for (Object[] p : pending) {
                l.add(p[0]);
            }
        }
        return l;
    }

    /** Completes every queued message on the "netty" thread; waits for it. Returns the thread's name. */
    public String complete(boolean confirmed, short code) {
        try {
            return netty.submit(() -> {
                List<Object[]> l;
                synchronized (pending) {
                    l = new ArrayList<Object[]>(pending);
                    pending.clear();
                }
                for (Object[] p : l) {
                    ConfirmationStatus status = new ConfirmationStatus((Message) p[0], confirmed, code);
                    ((ConfirmationHandler) p[1]).handle(status);
                }
                return Thread.currentThread().getName();
            }).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void close() {
        netty.shutdownNow();
    }
}
