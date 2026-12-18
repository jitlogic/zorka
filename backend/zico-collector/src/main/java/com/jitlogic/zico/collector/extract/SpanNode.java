package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.Span;
import java.util.List;

/** A Span and the Spans that name it as their parent. */
public record SpanNode(Span span, List<SpanNode> children) {

    public SpanNode {
        children = children == null ? List.of() : List.copyOf(children);
    }
}
