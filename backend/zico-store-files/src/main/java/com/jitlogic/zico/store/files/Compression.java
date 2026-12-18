package com.jitlogic.zico.store.files;

/** Compression of new segments; readers decide by the file extension. */
public enum Compression {
    /** {@code .jsonl} */
    NONE,
    /** {@code .jsonl.gz}, sync-flushed per Span */
    GZIP
}
