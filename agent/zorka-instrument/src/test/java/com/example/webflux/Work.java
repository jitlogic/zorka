package com.example.webflux;

import java.util.Map;

/** Work run on a scheduler thread: a traced method that the Call Tree of the resumed Span shows. */
public final class Work {

    private Work() {
    }

    public static void onScheduler(Map<String, Object> result, String how) {
        result.put("thread." + how, Thread.currentThread().getName());
    }
}
