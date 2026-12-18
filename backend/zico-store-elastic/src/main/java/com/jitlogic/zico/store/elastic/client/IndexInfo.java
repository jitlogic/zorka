package com.jitlogic.zico.store.elastic.client;

/** One row of {@code _cat/indices}. */
public record IndexInfo(String name, String health, String status, long docsCount, long storeSizeBytes) {}
