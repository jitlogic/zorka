package com.jitlogic.zico.testkit;

/** Outcome of replaying one Raw Dump entry: its index in the replayed list, its uri and the HTTP status. */
public record ReplayResult(int index, String uri, int status) {
}
