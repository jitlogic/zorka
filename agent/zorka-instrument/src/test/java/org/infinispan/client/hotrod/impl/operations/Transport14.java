package org.infinispan.client.hotrod.impl.operations;

import org.infinispan.client.hotrod.impl.Transport;

import java.util.concurrent.CompletableFuture;

/** Sends with the operations of Hot Rod 14.0 to 15.0. */
public class Transport14 implements Transport {

    /** Sends every request a second time, as a retry after a connection loss. */
    public static volatile boolean retry;

    @Override
    public CompletableFuture<Object> send(Object key, Object value, Object answer) {
        KeyOperation<Object> op = new KeyOperation<Object>(key, value, answer);
        op.execute();
        if (retry) {
            op.execute();
        }
        return op;
    }
}
