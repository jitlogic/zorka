package org.infinispan.client.hotrod.impl.operations;

import java.util.concurrent.CompletableFuture;

/**
 * Fake of the operation of Hot Rod 15.2 and later: an interface, unlike the class of 14.0 of the same name, so these
 * sources are compiled by the test and loaded ahead of the test classes.
 */
public interface HotRodOperation<T> {

    CompletableFuture<T> asCompletableFuture();

    /** The result of a successful response. */
    T answer();
}
