package com.example.webflux;

import org.reactivestreams.Publisher;

import java.util.Iterator;
import java.util.List;

/** A body publisher of fixed elements; iterable, so the codec fakes encode it without subscribing. */
public final class Items implements Publisher<Object>, Iterable<Object> {

    private final List<?> items;

    public Items(List<?> items) {
        this.items = items;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Iterator<Object> iterator() {
        return (Iterator<Object>) items.iterator();
    }
}
