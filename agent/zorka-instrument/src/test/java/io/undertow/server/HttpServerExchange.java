package io.undertow.server;

import com.example.http.TestConnection;
import com.example.http.TestExchange;
import com.example.http.TestRequest;
import com.example.http.TestResponse;

/**
 * Test stub under Undertow's name ({@code UNDERTOW_ASYNC_END} hooks {@code invokeExchangeCompleteListeners}): an
 * exchange with the I/O-thread and completion state set by the test.
 */
public class HttpServerExchange extends TestExchange {

    private volatile boolean inIoThread;
    private volatile boolean complete;
    /** When ≥ 0: reads of {@link #isComplete} left that answer false (then true: a racing completion). */
    private final java.util.concurrent.atomic.AtomicInteger openReads = new java.util.concurrent.atomic.AtomicInteger(-1);

    private final TestConnection connection = new TestConnection();

    public TestConnection getConnection() {
        return connection;
    }

    /** As Undertow when a write fails: closes the connection, which ends the exchange. */
    public void connectionClosed() {
        connection.close();
        endExchange();
    }

    public HttpServerExchange(TestRequest request, TestResponse response) {
        super(request, response);
    }

    public void state(boolean inIoThread, boolean complete) {
        this.inIoThread = inIoThread;
        this.complete = complete;
    }

    public boolean isInIoThread() {
        return inIoThread;
    }

    public boolean isComplete() {
        if (openReads.get() >= 0) {
            return openReads.getAndDecrement() <= 0;
        }
        return complete;
    }

    public void completeAfter(int reads) {
        openReads.set(reads);
    }

    /** As Undertow: marks the exchange complete, then runs the completion listeners. */
    public void endExchange() {
        complete = true;
        invokeExchangeCompleteListeners();
    }

    private void invokeExchangeCompleteListeners() {
        // listeners
    }
}
