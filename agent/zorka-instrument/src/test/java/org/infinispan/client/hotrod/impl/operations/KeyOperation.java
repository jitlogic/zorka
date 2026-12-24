package org.infinispan.client.hotrod.impl.operations;

/** An operation of the fake on one key. */
public class KeyOperation<T> extends HotRodOperation<T> {

    public KeyOperation(Object key, Object value, T answer) {
        super(key, value, answer);
    }
}
