package com.jitlogic.zico.collector;

import java.util.List;

/**
 * One page of search results.
 *
 * @param more further matches exist after {@code offset + limit}
 */
public record SpanPage(List<Span> spans, boolean more) {

    public SpanPage {
        spans = List.copyOf(spans);
    }
}
