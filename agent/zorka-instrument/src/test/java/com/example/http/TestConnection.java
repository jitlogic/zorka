package com.example.http;

/** A connection with {@code isOpen()}, as Undertow's {@code ServerConnection}. Not instrumented. */
public class TestConnection {

    private volatile boolean open = true;

    public boolean isOpen() {
        return open;
    }

    public void close() {
        open = false;
    }
}
