package com.jitlogic.zico.store.elastic.client;

/** Document count and store sizes of an index (or pattern). */
public record IndexStats(long docsCount, long primariesStoreBytes, long totalStoreBytes) {}
