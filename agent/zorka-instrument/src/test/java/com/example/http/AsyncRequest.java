package com.example.http;

/**
 * A request with the async state servlet containers expose, set by the test: Tomcat's connector Request
 * ({@code isAsyncStarted}, {@code getAsyncContextInternal}, {@code getResponse}), Jetty's base Request
 * ({@code getDispatcherType}) and the per-request key objects of Jetty 12. Not instrumented.
 */
public class AsyncRequest extends TestRequest {

    private final TestResponse response;
    private volatile boolean asyncStarted;
    private volatile Object asyncContext;
    private volatile String dispatcherType = "REQUEST";
    private volatile Object channelState;
    /** When ≥ 0: reads of {@link #isAsyncStarted} left that answer true (then false). */
    private final java.util.concurrent.atomic.AtomicInteger startedReads =
        new java.util.concurrent.atomic.AtomicInteger(-1);

    public AsyncRequest(String method, String uri, int status) {
        super(method, uri);
        this.response = new TestResponse(status);
    }

    public TestResponse getResponse() {
        return response;
    }

    public boolean isAsyncStarted() {
        if (startedReads.get() >= 0) {
            return startedReads.getAndDecrement() > 0;
        }
        return asyncStarted;
    }

    /** The next {@code reads} reads of {@link #isAsyncStarted} answer true, later ones false (a racing completion). */
    public AsyncRequest asyncStartedFor(int reads) {
        startedReads.set(reads);
        return this;
    }

    public AsyncRequest asyncStarted(boolean started) {
        this.asyncStarted = started;
        return this;
    }

    public Object getAsyncContextInternal() {
        return asyncContext;
    }

    public AsyncRequest asyncContext(Object ctx) {
        this.asyncContext = ctx;
        return this;
    }

    /** As Jetty's base request: {@code REQUEST}, {@code ASYNC}, {@code ERROR} (an enum's name there). */
    public String getDispatcherType() {
        return dispatcherType;
    }

    public AsyncRequest dispatcherType(String type) {
        this.dispatcherType = type;
        return this;
    }

    /** As Jetty 9 to 11's base request: its channel state; null (as an old Jetty without the method) by default. */
    public Object getHttpChannelState() {
        return channelState;
    }

    public AsyncRequest channelState(Object state) {
        this.channelState = state;
        return this;
    }

    /** As Jetty 12's {@code ServletContextRequest}: the per-request servlet API request is this object. */
    public AsyncRequest getServletApiRequest() {
        return this;
    }
}
