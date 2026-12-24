package oracle.ucp;

/** Fake of UCP's pool statistics: the getters the Probes read. */
public class UniversalConnectionPoolStatistics {

    public volatile int pendingRequestsCount;
    public volatile long cumulativeConnectionBorrowedCount;
    /** In milliseconds. */
    public volatile long cumulativeConnectionWaitTime;
    public volatile int cumulativeFailedConnectionWaitCount;
    /** Makes the getter of the borrowed count throw. */
    public volatile boolean broken;

    public int getPendingRequestsCount() {
        return pendingRequestsCount;
    }

    public long getCumulativeConnectionBorrowedCount() {
        if (broken) {
            throw new IllegalStateException("pool is broken");
        }
        return cumulativeConnectionBorrowedCount;
    }

    public long getCumulativeConnectionWaitTime() {
        return cumulativeConnectionWaitTime;
    }

    public int getCumulativeFailedConnectionWaitCount() {
        return cumulativeFailedConnectionWaitCount;
    }
}
