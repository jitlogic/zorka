package com.example.http;

/** Instrumented fixture: the methods the fixture Module {@code test/http-ext} hooks; their bodies do nothing. */
public class ExtCalls implements Ext {

    @Override
    public void attr(String value) {
    }

    @Override
    public void register(Object key) {
    }

    @Override
    public void keyed(Object key, String value) {
    }

    @Override
    public void route(String template) {
    }

    @Override
    public void exchange(Object exchange, String value) {
    }
}
