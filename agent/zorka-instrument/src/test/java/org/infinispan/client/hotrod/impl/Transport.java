package org.infinispan.client.hotrod.impl;

import java.util.concurrent.CompletableFuture;

/** How the fake caches send a request: with the operations of one Hot Rod generation. */
public interface Transport {

    CompletableFuture<Object> send(Object key, Object value, Object answer);
}
