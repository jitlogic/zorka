package com.example.schedulingapp;

import java.util.function.Consumer;

/** A bean with a reactive scheduled method. */
public class Reactive {

    private final Consumer<Object> publisher;

    public Reactive(Consumer<Object> publisher) {
        this.publisher = publisher;
    }

    public Consumer<Object> reactiveTick() {
        return publisher;
    }
}
