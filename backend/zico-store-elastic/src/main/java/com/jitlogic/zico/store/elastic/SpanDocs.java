package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.CborPayload;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.Span;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Span ↔ Elasticsearch document, the index mapping and attribute-key normalisation.
 *
 * <p>{@code attrs} and {@code exception} keep the exact Span data (not indexed); {@code attrIndex} (flattened, keys
 * normalised, values {@code "<v>\t<k>"}), {@code attrKeys} and {@code fulltext} exist only for searching and are
 * excluded from {@code _source}.
 */
final class SpanDocs {

    static final String ATTR_INDEX = "attrIndex";
    static final String ATTR_KEYS = "attrKeys";
    static final String FULLTEXT = "fulltext";
    static final String TDATA = "tdata";
    static final String SDATA = "sdata";

    /** Longest normalised key: zico-clj cut {@code "attrs." + key} at 255 chars. */
    static final int MAX_KEY = 249;

    private static final Pattern KEY_CHARS = Pattern.compile("[/*?\"<>| \n\t\r,:]");
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
    private static final Base64.Encoder B64 = Base64.getEncoder();
    private static final Base64.Decoder B64D = Base64.getDecoder();

    private SpanDocs() {
    }

    /**
     * zico-clj {@code str->akey}: {@code / * ? " < > |}, space, {@code \n \t \r , :} → {@code _}; one leading
     * {@code _} or {@code .} dropped; {@code .} → {@code _}; lower case; at most 249 chars. An empty result becomes
     * {@code _} (flattened keys must not be empty).
     */
    static String normaliseKey(String key) {
        String k = KEY_CHARS.matcher(key).replaceAll("_");
        if (k.startsWith("_") || k.startsWith(".")) {
            k = k.substring(1);
        }
        k = k.replace('.', '_').toLowerCase(Locale.ROOT);
        if (k.length() > MAX_KEY) {
            k = k.substring(0, MAX_KEY);
        }
        return k.isEmpty() ? "_" : k;
    }

    /** The {@code attrIndex} value of one attribute: {@code "<v>\t<k>"}, tabs in both replaced by spaces. */
    static String attrIndexValue(String key, String value) {
        return value.replace('\t', ' ') + "\t" + key.replace('\t', ' ');
    }

    /** Settings and mappings of a new index. */
    static ObjectNode mapping(ElasticStoreConfig cfg) {
        ObjectNode body = NODES.objectNode();
        ObjectNode settings = body.putObject("settings");
        settings.put("number_of_shards", cfg.shards());
        settings.put("number_of_replicas", cfg.replicas());
        ObjectNode mappings = body.putObject("mappings");
        mappings.put("dynamic", "strict");
        mappings.putObject("_source").putArray("excludes").add(ATTR_INDEX).add(ATTR_KEYS).add(FULLTEXT);
        ObjectNode p = mappings.putObject("properties");
        for (String f : List.of("traceId", "spanId", "parentId", "traceType", "klass", "method")) {
            keyword(p, f);
        }
        p.putObject("root").put("type", "boolean");
        p.putObject("error").put("type", "boolean");
        p.putObject("tstamp").put("type", "date").put("format", "epoch_millis");
        for (String f : List.of("durationNs", "calls", "recs", "errors", "seq")) {
            p.putObject(f).put("type", "long");
        }
        p.putObject("attrs").put("type", "object").put("enabled", false);
        p.putObject("exception").put("type", "object").put("enabled", false);
        p.putObject(ATTR_INDEX).put("type", "flattened").put("ignore_above", 8191);
        keyword(p, ATTR_KEYS);
        p.putObject(FULLTEXT).put("type", "wildcard");
        p.putObject(TDATA).put("type", "binary");
        p.putObject(SDATA).put("type", "binary");
        return body;
    }

    private static void keyword(ObjectNode props, String field) {
        props.putObject(field).put("type", "keyword").put("ignore_above", 1024);
    }

    /**
     * The document of {@code span}; {@code seq} orders by arrival. Null strings are left out; a payload other than
     * {@link CborPayload} is not stored.
     */
    static ObjectNode toDoc(Span span, long seq) {
        ObjectNode d = NODES.objectNode();
        d.put("traceId", span.traceId());
        d.put("spanId", Span.hex(span.spanId()));
        if (!span.isRoot()) {
            d.put("parentId", Span.hex(span.parentId()));
        }
        putIfSet(d, "traceType", span.traceType());
        putIfSet(d, "klass", span.klass());
        putIfSet(d, "method", span.method());
        d.put("root", span.isRoot());
        d.put("error", span.error());
        d.put("tstamp", span.tstamp());
        d.put("durationNs", span.durationNs());
        d.put("calls", span.calls());
        d.put("recs", span.recs());
        d.put("errors", span.errors());
        d.put("seq", seq);

        ArrayNode fulltext = d.putArray(FULLTEXT);
        fulltext.add((span.klass() != null ? span.klass() : "") + "." + (span.method() != null ? span.method() : ""));
        if (!span.attrs().isEmpty()) {
            ObjectNode attrs = d.putObject("attrs");
            ObjectNode index = d.putObject(ATTR_INDEX);
            ArrayNode keys = d.putArray(ATTR_KEYS);
            for (Map.Entry<String, String> a : span.attrs().entrySet()) {
                attrs.put(a.getKey(), a.getValue());
                keys.add(a.getKey());
                fulltext.add(a.getKey());
                fulltext.add(a.getValue());
                String nk = normaliseKey(a.getKey());
                String v = attrIndexValue(a.getKey(), a.getValue());
                JsonNode old = index.get(nk);
                if (old == null) {
                    index.put(nk, v);
                } else if (old.isArray()) {
                    ((ArrayNode) old).add(v);
                } else {
                    index.putArray(nk).add(old).add(v);
                }
            }
        }
        if (span.exception() != null) {
            d.set("exception", exceptionNode(span.exception()));
        }
        if (span.payload() instanceof CborPayload p) {
            d.put(TDATA, B64.encodeToString(p.traceData()));
            d.put(SDATA, B64.encodeToString(p.symbolData()));
        }
        return d;
    }

    private static void putIfSet(ObjectNode d, String field, String value) {
        if (value != null) {
            d.put(field, value);
        }
    }

    private static ObjectNode exceptionNode(ExceptionInfo e) {
        ObjectNode n = NODES.objectNode();
        putIfSet(n, "class", e.className());
        putIfSet(n, "message", e.message());
        ArrayNode stack = n.putArray("stack");
        e.stack().forEach(stack::add);
        if (e.cause() != null) {
            n.set("cause", exceptionNode(e.cause()));
        }
        return n;
    }

    /** The Span of a document {@code _source}; its payload only when {@code withPayload} and stored. */
    static Span fromSource(JsonNode src, boolean withPayload) {
        JsonNode parent = src.get("parentId");
        Map<String, String> attrs = new LinkedHashMap<>();
        JsonNode an = src.get("attrs");
        if (an != null && an.isObject()) {
            for (Map.Entry<String, JsonNode> e : an.properties()) {
                attrs.put(e.getKey(), e.getValue().asString());
            }
        }
        JsonNode ex = src.get("exception");
        CborPayload payload = null;
        if (withPayload && src.hasNonNull(TDATA) && src.hasNonNull(SDATA)) {
            payload = new CborPayload(B64D.decode(src.get(TDATA).asString()), B64D.decode(src.get(SDATA).asString()));
        }
        return new Span(
                src.get("traceId").asString(),
                hexId(src.get("spanId")),
                parent != null && !parent.isNull() ? hexId(parent) : 0,
                text(src, "traceType"),
                src.path("tstamp").asLong(),
                src.path("durationNs").asLong(),
                src.path("calls").asLong(),
                src.path("recs").asInt(),
                src.path("errors").asInt(),
                src.path("error").asBoolean(),
                text(src, "klass"),
                text(src, "method"),
                attrs,
                ex != null && ex.isObject() ? exceptionOf(ex) : null,
                payload);
    }

    private static long hexId(JsonNode n) {
        return Long.parseUnsignedLong(n.asString(), 16);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static ExceptionInfo exceptionOf(JsonNode n) {
        List<String> stack = new ArrayList<>();
        for (JsonNode f : n.path("stack")) {
            stack.add(f.asString());
        }
        JsonNode cause = n.get("cause");
        return new ExceptionInfo(text(n, "class"), text(n, "message"), stack,
                cause != null && cause.isObject() ? exceptionOf(cause) : null);
    }
}
