package com.jitlogic.zico.collector.extract;

import com.jitlogic.zico.collector.ExceptionInfo;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One Method Call of a Call Tree.
 *
 * @param method     {@code "<class>.<method>()"}
 * @param offsetNs   start minus the start of the Span's root Method Call
 * @param error      this Method Call is in error by {@link com.jitlogic.zico.collector.ErrorRule}
 * @param attrs      wire order, unmodifiable
 * @param exception  the first exception this Method Call holds; may be null
 * @param children   wire order, unmodifiable
 */
public record MethodCall(String method, long durationNs, long offsetNs, boolean error, Map<String, String> attrs,
                         ExceptionInfo exception, List<MethodCall> children) {

    public MethodCall {
        attrs = attrs == null || attrs.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attrs));
        children = children == null ? List.of() : List.copyOf(children);
    }
}
