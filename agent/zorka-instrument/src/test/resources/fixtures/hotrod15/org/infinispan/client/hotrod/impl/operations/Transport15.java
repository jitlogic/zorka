package org.infinispan.client.hotrod.impl.operations;

import org.infinispan.client.hotrod.impl.Transport;
import org.infinispan.client.hotrod.impl.transport.netty.OperationDispatcher;

import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;

/** Sends with the dispatcher of Hot Rod 15.2 and later. */
public class Transport15 implements Transport {

    /** Wraps every operation. */
    public static volatile boolean wrapped;
    /** Sends to one address, as the near cache with a bloom filter does, without {@code execute}. */
    public static volatile boolean direct;
    /** How often the dispatcher sends a failed request again. */
    public static volatile int retries;

    private final OperationDispatcher dispatcher = new OperationDispatcher();

    @Override
    public CompletableFuture<Object> send(Object key, Object value, Object answer) {
        dispatcher.retries = retries;
        HotRodOperation<Object> op = new AbstractHotRodOperation<Object>(key, value, answer) {
        };
        if (wrapped) {
            op = new DelegatingHotRodOperation<Object>(op) {
            };
        }
        if (direct) {
            return dispatcher.executeOnSingleAddress(op, InetSocketAddress.createUnresolved("ispn", 11222))
                .toCompletableFuture();
        }
        return dispatcher.execute(op).toCompletableFuture();
    }
}
