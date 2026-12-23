package com.example.cacheapp;

import java.util.concurrent.CompletableFuture;

/** A cache whose name cannot be asked and whose futures throw. */
public class HostileCache extends PlainCache {

    private final String name;

    public HostileCache(String name) {
        super(name);
        this.name = name;
    }

    @Override
    public String getName() {
        if (name == null) {
            throw new IllegalStateException("no name");
        }
        return name;
    }

    @Override
    public CompletableFuture<?> retrieve(Object key) {
        return new CompletableFuture<Object>() {
            @Override
            public boolean isDone() {
                throw new IllegalStateException("no state");
            }
        };
    }
}
