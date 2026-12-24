package com.example.schedulingapp;

/** A bean with a scheduled method that runs the test's body. */
public class Foo implements Ticker {

    private final Runnable body;

    public Foo(Runnable body) {
        this.body = body;
    }

    @Override
    public void tick() {
        body.run();
    }
}
