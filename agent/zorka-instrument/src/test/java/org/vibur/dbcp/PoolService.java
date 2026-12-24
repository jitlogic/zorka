package org.vibur.dbcp;

/** Fake of Vibur's pool: the semaphore its waiting threads queue on. */
public class PoolService {

    /** Stands for the {@code java.util.concurrent.Semaphore} of the real pool. */
    private final TakeSemaphore takeSemaphore = new TakeSemaphore();

    public TakeSemaphore fakeSemaphore() {
        return takeSemaphore;
    }

    public static final class TakeSemaphore {

        public volatile int queueLength;

        public int getQueueLength() {
            return queueLength;
        }
    }
}
