package com.example.http.mvc;

/** What the stub {@code DispatcherServlet} does: set by the test, read by the stub. Not instrumented. */
public class Scenario {

    /** Returned by {@code getHandler} (null: no mapping matched). */
    public Object chain;
    /** Thrown by the handler (null: none). */
    public Exception failure;
    /** The resolver does not resolve the failure: {@code processHandlerException} rethrows it. */
    public boolean unresolved;
    /** Response status a resolver sets when it resolves the failure. */
    public int resolvedStatus = 500;
    /** Handed to {@code render}, by a normal return and by a resolved exception (null: no view). */
    public Object view;
    /** Thrown by {@code render} (null: none). */
    public RuntimeException renderFailure;
    /** Takes time in {@code render}, milliseconds. */
    public long renderMillis;
    /** What {@code getHandler} returned to the last dispatch. */
    public Object seenChain;
    /** What the last dispatch handed to {@code render}: the view, or what the resolver returned. */
    public Object seenView;
}
