package org.hibernate.event.internal;

import org.hibernate.event.spi.FlushEvent;

/** Test fake: a flush that may fail. */
public class DefaultFlushEventListener {

    private final RuntimeException failure;

    public DefaultFlushEventListener(RuntimeException failure) {
        this.failure = failure;
    }

    public void onFlush(FlushEvent event) {
        if (failure != null) {
            throw failure;
        }
    }
}
