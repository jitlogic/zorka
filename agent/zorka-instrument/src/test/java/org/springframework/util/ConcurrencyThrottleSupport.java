package org.springframework.util;

/**
 * Fake with the shape of the real throttle: a private count without a getter, and {@code beforeAccess} that blocks,
 * or rejects through {@code onAccessRejected}, while the limit is reached.
 */
public abstract class ConcurrencyThrottleSupport {

    private int concurrencyLimit = -1;

    private int concurrencyCount = 0;

    public void setConcurrencyLimit(int concurrencyLimit) {
        this.concurrencyLimit = concurrencyLimit;
    }

    public int getConcurrencyLimit() {
        return concurrencyLimit;
    }

    protected void beforeAccess() {
        if (concurrencyLimit == 0) {
            onAccessRejected("Concurrency limit set to NO_CONCURRENCY - not allowed to enter");
        }
        if (concurrencyLimit > 0) {
            synchronized (this) {
                if (concurrencyCount >= concurrencyLimit) {
                    onLimitReached();
                }
                concurrencyCount++;
            }
        }
    }

    protected void onLimitReached() {
        while (concurrencyCount >= concurrencyLimit) {
            try {
                wait();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                onAccessRejected("Thread was interrupted while waiting for access");
            }
        }
    }

    protected void onAccessRejected(String msg) {
        throw new IllegalStateException(msg);
    }

    protected void afterAccess() {
        if (concurrencyLimit >= 0) {
            synchronized (this) {
                concurrencyCount--;
                notify();
            }
        }
    }

    /** Not in the real one: takes a permit without {@code beforeAccess}, as a call that another test made. */
    public synchronized void occupy() {
        concurrencyCount++;
    }

    /** Not in the real one: gives such a permit back. */
    public void free() {
        afterAccess();
    }
}
