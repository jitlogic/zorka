package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.DecodedPayload;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A Span as one JSON line of a files segment ({@code docs/dev/files-format.md}), and back. Also the JSON form of Spans
 * and Call Trees in CLI output.
 */
public final class SpanJson {

    /** Schema version written in {@code v}; lines of any other version are rejected. */
    public static final int VERSION = 1;

    /**
     * Nesting depth allowed when writing and reading: unlimited, the same both ways, so every line written can be read
     * back. Each Method Call level of {@code tree} costs two levels (node and {@code children}), and agents record
     * trees thousands of levels deep; Jackson's default (500) would reject them. {@code tree} is written and parsed
     * without recursion, so depth does not reach the Java stack.
     */
    private static final int MAX_DEPTH = Integer.MAX_VALUE;
    private static final JsonMapper MAPPER = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(MAX_DEPTH).build())
            .streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(MAX_DEPTH).build())
            .build()).build();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final DateTimeFormatter TS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private SpanJson() {
    }

    /**
     * The line of {@code span}, keys in schema order.
     *
     * @param withTree add {@code tree}, the Span's Call Tree ({@link CallTrees#of}; the Span needs its payload)
     */
    public static ObjectNode spanNode(Span span, boolean withTree) {
        ObjectNode n = NODES.objectNode();
        n.put("v", VERSION);
        n.put("traceId", span.traceId());
        n.put("spanId", Span.hex(span.spanId()));
        if (span.isRoot()) {
            n.putNull("parentId");
        } else {
            n.put("parentId", Span.hex(span.parentId()));
        }
        n.put("ts", TS.format(Instant.ofEpochMilli(span.tstamp())));
        n.put("tsMillis", span.tstamp());
        n.put("durationNs", span.durationNs());
        n.put("calls", span.calls());
        n.put("recs", span.recs());
        n.put("errors", span.errors());
        n.put("error", span.error());
        n.put("type", span.traceType());
        n.put("class", span.klass());
        n.put("method", span.method());
        n.set("attrs", attrsNode(span.attrs()));
        n.set("exception", exceptionNode(span.exception()));
        if (withTree) {
            n.set("tree", callNode(CallTrees.of(span)));
        }
        return n;
    }

    /**
     * One node of {@code tree}, with its subtree: {@code error} omitted when false, {@code attrs}/{@code children} when
     * empty, {@code exception} when null. Built without recursion, so any depth works.
     */
    public static ObjectNode callNode(MethodCall call) {
        ObjectNode root = callFields(call);
        Deque<Map.Entry<MethodCall, ObjectNode>> todo = new ArrayDeque<>();
        todo.push(Map.entry(call, root));
        while (!todo.isEmpty()) {
            Map.Entry<MethodCall, ObjectNode> e = todo.pop();
            if (!e.getKey().children().isEmpty()) {
                ArrayNode a = e.getValue().putArray("children");
                for (MethodCall c : e.getKey().children()) {
                    ObjectNode n = callFields(c);
                    a.add(n);
                    todo.push(Map.entry(c, n));
                }
            }
        }
        return root;
    }

    /** A node of {@code tree} without its {@code children}. */
    private static ObjectNode callFields(MethodCall call) {
        ObjectNode n = NODES.objectNode();
        n.put("method", call.method());
        n.put("durationNs", call.durationNs());
        n.put("offsetNs", call.offsetNs());
        if (call.error()) {
            n.put("error", true);
        }
        if (!call.attrs().isEmpty()) {
            n.set("attrs", attrsNode(call.attrs()));
        }
        if (call.exception() != null) {
            n.set("exception", exceptionNode(call.exception()));
        }
        return n;
    }

    /**
     * Compact one-line JSON of any node (object, array or scalar), written with an explicit stack and no nesting
     * limit. Use it instead of {@code toString()} or {@code writeValueAsString} for Call Trees, which are thousands
     * of levels deep.
     */
    public static String write(JsonNode node) {
        StringWriter w = new StringWriter();
        try (JsonGenerator g = MAPPER.createGenerator(w)) {
            writeTree(g, node);
        }
        return w.toString();
    }

    /** Writes {@code node} with an explicit stack: Jackson's own tree serialization recurses per level. */
    private static void writeTree(JsonGenerator g, JsonNode node) {
        Deque<Iterator<?>> open = new ArrayDeque<>();
        Deque<Boolean> isObject = new ArrayDeque<>();
        JsonNode next = node;
        while (true) {
            if (next != null) {
                if (next.isObject()) {
                    g.writeStartObject();
                    open.push(next.properties().iterator());
                    isObject.push(true);
                } else if (next.isArray()) {
                    g.writeStartArray();
                    open.push(next.values().iterator());
                    isObject.push(false);
                } else {
                    g.writeTree(next);
                }
                next = null;
            }
            if (open.isEmpty()) {
                return;
            }
            Iterator<?> it = open.peek();
            if (!it.hasNext()) {
                open.pop();
                if (isObject.pop()) {
                    g.writeEndObject();
                } else {
                    g.writeEndArray();
                }
            } else if (isObject.peek()) {
                @SuppressWarnings("unchecked")
                Map.Entry<String, JsonNode> e = (Map.Entry<String, JsonNode>) it.next();
                g.writeName(e.getKey());
                next = e.getValue();
            } else {
                next = (JsonNode) it.next();
            }
        }
    }

    /**
     * Parses one line. {@code tree} is skipped unparsed unless {@code withPayload}; then the Span carries
     * {@code new DecodedPayload(tree)}.
     *
     * @throws IllegalArgumentException if the line is not a JSON object of schema version 1 with the Span metadata
     * @throws IllegalStateException    if {@code withPayload} and {@code tree} is missing or not a Call Tree
     *                                  ({@code "corrupt tree: ..."})
     */
    public static Span parseLine(String line, boolean withPayload) {
        try (JsonParser p = MAPPER.createParser(line)) {
            return parse(p, withPayload);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("unparsable span line: " + e.getOriginalMessage(), e);
        }
    }

    private static Span parse(JsonParser p, boolean withPayload) {
        if (p.nextToken() != JsonToken.START_OBJECT) {
            throw new IllegalArgumentException("span line is not a JSON object");
        }
        long v = -1;
        String traceId = null;
        Long spanId = null;
        long parentId = 0;
        Long tstamp = null;
        long durationNs = 0;
        long calls = 0;
        long recs = 0;
        long errors = 0;
        boolean error = false;
        String type = null;
        String klass = null;
        String method = null;
        Map<String, String> attrs = Map.of();
        ExceptionInfo exception = null;
        MethodCall tree = null;
        String name;
        while ((name = p.nextName()) != null) {
            JsonToken t = p.nextToken();
            switch (name) {
                case "v" -> v = longValue(p, t, name);
                case "traceId" -> traceId = string(p, t, name);
                case "spanId" -> spanId = hexValue(p, t, name);
                case "parentId" -> parentId = t == JsonToken.VALUE_NULL ? 0 : hexValue(p, t, name);
                case "tsMillis" -> tstamp = longValue(p, t, name);
                case "durationNs" -> durationNs = longValue(p, t, name);
                case "calls" -> calls = longValue(p, t, name);
                case "recs" -> recs = longValue(p, t, name);
                case "errors" -> errors = longValue(p, t, name);
                case "error" -> error = bool(t, name);
                case "type" -> type = string(p, t, name);
                case "class" -> klass = string(p, t, name);
                case "method" -> method = string(p, t, name);
                case "attrs" -> attrs = attrs(p, t);
                case "exception" -> exception = t == JsonToken.VALUE_NULL ? null
                        : exceptionOf(p.readValueAsTree(), IllegalArgumentException::new);
                case "tree" -> {
                    if (withPayload) {
                        tree = t == JsonToken.VALUE_NULL ? null : readTree(p, t);
                    } else {
                        p.skipChildren();
                    }
                }
                default -> p.skipChildren(); // ts and unknown keys
            }
        }
        if (p.nextToken() != null) {
            throw new IllegalArgumentException("trailing data after the span object");
        }
        if (v != VERSION) {
            throw new IllegalArgumentException("unsupported span line version: " + v);
        }
        if (traceId == null || spanId == null || tstamp == null) {
            throw new IllegalArgumentException("span line lacks traceId, spanId or tsMillis");
        }
        Span span = new Span(traceId, spanId, parentId, type, tstamp, durationNs, calls, (int) recs, (int) errors,
                error, klass, method, attrs, exception, null);
        if (!withPayload) {
            return span;
        }
        if (tree == null) {
            throw new IllegalStateException("corrupt tree: span " + Span.hex(spanId) + " has no tree");
        }
        return span.withPayload(new DecodedPayload(tree));
    }

    private static long longValue(JsonParser p, JsonToken t, String name) {
        if (t != JsonToken.VALUE_NUMBER_INT) {
            throw new IllegalArgumentException(name + " is not an integer");
        }
        return p.getLongValue();
    }

    private static String string(JsonParser p, JsonToken t, String name) {
        if (t == JsonToken.VALUE_NULL) {
            return null;
        }
        if (t != JsonToken.VALUE_STRING) {
            throw new IllegalArgumentException(name + " is not a string");
        }
        return p.getString();
    }

    private static long hexValue(JsonParser p, JsonToken t, String name) {
        String s = string(p, t, name);
        if (s == null) {
            throw new IllegalArgumentException(name + " is null");
        }
        try {
            return Long.parseUnsignedLong(s, 16);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " is not hex: " + s, e);
        }
    }

    private static boolean bool(JsonToken t, String name) {
        if (t != JsonToken.VALUE_TRUE && t != JsonToken.VALUE_FALSE) {
            throw new IllegalArgumentException(name + " is not a boolean");
        }
        return t == JsonToken.VALUE_TRUE;
    }

    private static Map<String, String> attrs(JsonParser p, JsonToken t) {
        if (t != JsonToken.START_OBJECT) {
            throw new IllegalArgumentException("attrs is not an object");
        }
        Map<String, String> m = new LinkedHashMap<>();
        String k;
        while ((k = p.nextName()) != null) {
            String val = string(p, p.nextToken(), "attrs." + k);
            if (val == null) {
                throw new IllegalArgumentException("attrs." + k + " is null");
            }
            m.put(k, val);
        }
        return m;
    }

    private static ObjectNode attrsNode(Map<String, String> attrs) {
        ObjectNode a = NODES.objectNode();
        attrs.forEach(a::put);
        return a;
    }

    private static JsonNode exceptionNode(ExceptionInfo e) {
        if (e == null) {
            return NODES.nullNode();
        }
        ObjectNode n = NODES.objectNode();
        n.put("class", e.className());
        n.put("message", e.message());
        ArrayNode stack = n.putArray("stack");
        e.stack().forEach(stack::add);
        n.set("cause", exceptionNode(e.cause()));
        return n;
    }

    private static ExceptionInfo exceptionOf(JsonNode n, Function<String, RuntimeException> fail) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isObject()) {
            throw fail.apply("exception is not an object");
        }
        List<String> stack = new ArrayList<>();
        JsonNode s = n.get("stack");
        if (s != null && !s.isNull()) {
            if (!s.isArray()) {
                throw fail.apply("exception.stack is not an array");
            }
            for (JsonNode f : s.values()) {
                stack.add(text(f, "exception.stack", fail));
            }
        }
        return new ExceptionInfo(text(n.get("class"), "exception.class", fail),
                text(n.get("message"), "exception.message", fail), stack, exceptionOf(n.get("cause"), fail));
    }

    private static String text(JsonNode n, String name, Function<String, RuntimeException> fail) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isString()) {
            throw fail.apply(name + " is not a string");
        }
        return n.stringValue();
    }

    private static final Function<String, RuntimeException> CORRUPT_TREE =
            m -> new IllegalStateException("corrupt tree: " + m);

    /** A Method Call under construction while its node is parsed. */
    private static final class Node {
        String method;
        Long durationNs;
        Long offsetNs;
        boolean error;
        Map<String, String> attrs = Map.of();
        ExceptionInfo exception;
        final List<MethodCall> children = new ArrayList<>();

        MethodCall build() {
            if (method == null || durationNs == null || offsetNs == null) {
                throw CORRUPT_TREE.apply("node lacks method, durationNs or offsetNs");
            }
            return new MethodCall(method, durationNs, offsetNs, error, attrs, exception, children);
        }
    }

    /**
     * Parses {@code tree}, whose first token {@code t} the parser is at, with an explicit stack of open nodes (no
     * recursion, so any depth works).
     */
    private static MethodCall readTree(JsonParser p, JsonToken t) {
        if (t != JsonToken.START_OBJECT) {
            throw CORRUPT_TREE.apply("node is not an object");
        }
        Deque<Node> open = new ArrayDeque<>();
        open.push(new Node());
        while (true) {
            Node n = open.peek();
            JsonToken tok = p.nextToken();
            if (tok == JsonToken.END_OBJECT) {
                open.pop();
                MethodCall done = n.build();
                if (open.isEmpty()) {
                    return done;
                }
                open.peek().children.add(done);
                nextChild(p, open); // still inside the parent's children array
                continue;
            }
            if (tok != JsonToken.PROPERTY_NAME) {
                throw CORRUPT_TREE.apply("unexpected " + tok);
            }
            String name = p.currentName();
            JsonToken v = p.nextToken();
            switch (name) {
                case "method" -> n.method = treeString(p, v, "method");
                case "durationNs" -> n.durationNs = treeLong(p, v, "durationNs");
                case "offsetNs" -> n.offsetNs = treeLong(p, v, "offsetNs");
                case "error" -> {
                    if (v != JsonToken.VALUE_TRUE && v != JsonToken.VALUE_FALSE) {
                        throw CORRUPT_TREE.apply("error is not a boolean");
                    }
                    n.error = v == JsonToken.VALUE_TRUE;
                }
                case "attrs" -> {
                    if (v != JsonToken.START_OBJECT) {
                        throw CORRUPT_TREE.apply("attrs is not an object");
                    }
                    Map<String, String> m = new LinkedHashMap<>();
                    String k;
                    while ((k = p.nextName()) != null) {
                        m.put(k, treeString(p, p.nextToken(), "attrs." + k));
                    }
                    n.attrs = m;
                }
                case "exception" -> n.exception = v == JsonToken.VALUE_NULL ? null
                        : exceptionOf(p.readValueAsTree(), CORRUPT_TREE);
                case "children" -> {
                    if (v != JsonToken.START_ARRAY) {
                        throw CORRUPT_TREE.apply("children is not an array");
                    }
                    nextChild(p, open);
                }
                default -> p.skipChildren();
            }
        }
    }

    /** Inside a {@code children} array: opens the next child node, or consumes the array's end. */
    private static void nextChild(JsonParser p, Deque<Node> open) {
        JsonToken t = p.nextToken();
        if (t == JsonToken.START_OBJECT) {
            open.push(new Node());
        } else if (t != JsonToken.END_ARRAY) {
            throw CORRUPT_TREE.apply("node is not an object");
        }
    }

    private static String treeString(JsonParser p, JsonToken t, String name) {
        if (t != JsonToken.VALUE_STRING) {
            throw CORRUPT_TREE.apply(name + " is not a string");
        }
        return p.getString();
    }

    private static long treeLong(JsonParser p, JsonToken t, String name) {
        if (t != JsonToken.VALUE_NUMBER_INT) {
            throw CORRUPT_TREE.apply(name + " is not an integer");
        }
        return p.getLongValue();
    }
}
