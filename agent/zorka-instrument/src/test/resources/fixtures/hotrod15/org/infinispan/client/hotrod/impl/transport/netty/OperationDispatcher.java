package org.infinispan.client.hotrod.impl.transport.netty;

import org.infinispan.client.hotrod.impl.Server;
import org.infinispan.client.hotrod.impl.operations.HotRodOperation;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CompletionStage;

/**
 * Fake of the dispatcher of Hot Rod 15.2 and later: every send ends in {@code executeOnSingleAddress}, every response,
 * failure and client timeout in {@code handleResponse}, which completes the future or sends the operation again.
 */
public class OperationDispatcher {

    private final SocketAddress address = InetSocketAddress.createUnresolved("ispn", 11222);
    /** A failed request is sent again that many times. */
    public int retries;
    private long ids;

    public <E> CompletionStage<E> execute(HotRodOperation<E> operation) {
        return execute(operation, Collections.<SocketAddress>emptySet());
    }

    private <E> CompletionStage<E> execute(HotRodOperation<E> operation, Set<SocketAddress> failed) {
        return executeOnSingleAddress(operation, address);
    }

    public <E> CompletionStage<E> executeOnSingleAddress(final HotRodOperation<E> operation,
                                                         final SocketAddress target) {
        final long id = ++ids;
        Server.receive(failure -> {
            Throwable error = Server.timeout
                ? new SocketTimeoutException(operation + " timed out after 60000 ms") : failure;
            handleResponse(operation, id, target, error == null ? operation.answer() : null, error);
        });
        return operation.asCompletableFuture();
    }

    public <E> void handleResponse(HotRodOperation<E> operation, long id, SocketAddress source, E result,
                                   Throwable error) {
        if (error == null) {
            operation.asCompletableFuture().complete(result);
        } else if (retries > 0) {
            retries--;
            execute(operation, Collections.singleton(source));
        } else {
            operation.asCompletableFuture().completeExceptionally(error);
        }
    }
}
