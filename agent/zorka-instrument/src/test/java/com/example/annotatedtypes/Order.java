package com.example.annotatedtypes;

import java.util.Arrays;
import java.util.List;

/** What the annotated methods work on; loaded once, unlike their classes, so that tests can pass it. */
public class Order {

    public final String id;
    public String status;
    private final String secret = "s3";
    public final List<String> items = Arrays.asList("a", "b");

    public Order(String id, String status) {
        this.id = id;
        this.status = status;
    }

    public String getStatus() {
        return status;
    }

    @Override
    public String toString() {
        return "Order(" + id + "," + status + ")";
    }

    String secret() {
        return secret;
    }
}
