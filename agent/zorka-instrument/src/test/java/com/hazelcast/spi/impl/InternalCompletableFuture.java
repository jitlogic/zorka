package com.hazelcast.spi.impl;

import java.util.concurrent.CompletableFuture;

/** Fake of Hazelcast's future: the return type of the async map methods. */
public class InternalCompletableFuture<V> extends CompletableFuture<V> {
}
