package com.jitlogic.zico.store.elastic;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@link SpanQuery} and the Store's aggregations as Elasticsearch request bodies, and their responses back as
 * results. Every filter matches exactly what the memory Store's matcher matches.
 */
final class SpanQueries {

    /** Elasticsearch's {@code index.max_result_window}: {@code from + size} must not exceed it. */
    static final int WINDOW = 10_000;

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private SpanQueries() {
    }

    /** Whether the page starts beyond the hit window: it is empty, and no request is made. */
    static boolean outsideWindow(SpanQuery q) {
        return q.offset() >= WINDOW;
    }

    /**
     * The search body of a page inside the window: one hit more than {@code limit} (it sets {@link SpanPage#more()}),
     * newest first, payload fields only when {@link SpanQuery#withPayload()}.
     */
    static ObjectNode search(SpanQuery q) {
        ObjectNode body = NODES.objectNode();
        body.put("track_total_hits", false);
        body.put("from", q.offset());
        body.put("size", Math.min(q.limit() + 1, WINDOW - q.offset()));
        newestFirst(body);
        ArrayNode f = filters(body);
        if (q.traceId() != null) {
            term(f, "traceId", q.traceId());
        }
        if (q.spanId() != null) {
            term(f, "spanId", Span.hex(q.spanId()));
        }
        if (q.rootsOnly()) {
            f.addObject().putObject("term").put("root", true);
        }
        if (q.errorsOnly()) {
            f.addObject().putObject("term").put("error", true);
        }
        if (q.minDurationNs() > 0) {
            f.addObject().putObject("range").putObject("durationNs").put("gte", q.minDurationNs());
        }
        timeRange(f, q.from(), q.to());
        if (q.text() != null && !q.text().isEmpty()) {
            f.addObject().putObject("wildcard").putObject(SpanDocs.FULLTEXT)
                    .put("value", "*" + escapeWildcard(q.text()) + "*")
                    .put("case_insensitive", true);
        }
        for (Map.Entry<String, String> a : new TreeMap<>(q.attrs()).entrySet()) {
            term(f, SpanDocs.ATTR_INDEX + "." + SpanDocs.normaliseKey(a.getKey()),
                    SpanDocs.attrIndexValue(a.getKey(), a.getValue()));
        }
        if (!q.withPayload()) {
            body.putObject("_source").putArray("excludes").add(SpanDocs.TDATA).add(SpanDocs.SDATA);
        }
        return body;
    }

    /** {@code from <= tstamp < to} in ms rounded up; a bound beyond {@code long} ms is left out or matches none. */
    private static void timeRange(ArrayNode f, Instant from, Instant to) {
        long fromMs = from != null ? ceilMillis(from) : Long.MIN_VALUE;
        long toMs = to != null ? ceilMillis(to) : Long.MAX_VALUE;
        if (fromMs == Long.MAX_VALUE || toMs == Long.MIN_VALUE) {
            f.addObject().putObject("match_none");
            return;
        }
        if (fromMs == Long.MIN_VALUE && toMs == Long.MAX_VALUE) {
            return;
        }
        ObjectNode r = f.addObject().putObject("range").putObject("tstamp");
        if (fromMs != Long.MIN_VALUE) {
            r.put("gte", fromMs);
        }
        if (toMs != Long.MAX_VALUE) {
            r.put("lt", toMs);
        }
    }

    /** Epoch ms, a sub-millisecond part rounded up (as the memory Store); overflow gives MIN/MAX. */
    static long ceilMillis(Instant t) {
        try {
            return Math.multiplyExact(t.getEpochSecond(), 1000L) + (t.getNano() + 999_999) / 1_000_000;
        } catch (ArithmeticException e) {
            return t.getEpochSecond() < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
    }

    static String escapeWildcard(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '*' || c == '?') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /** The newest Span with both ids, with its payload. */
    static ObjectNode get(String traceId, long spanId) {
        ObjectNode body = NODES.objectNode();
        body.put("track_total_hits", false);
        body.put("size", 1);
        newestFirst(body);
        ArrayNode f = filters(body);
        term(f, "traceId", traceId.toLowerCase(Locale.ROOT));
        term(f, "spanId", Span.hex(spanId));
        return body;
    }

    /** Span count per (lowercased) Trace ID; {@code traceIds} must not be empty. */
    static ObjectNode spanCounts(Collection<String> traceIds) {
        Set<String> ids = lowercased(traceIds);
        ObjectNode body = aggregationOnly();
        ArrayNode terms = filters(body).addObject().putObject("terms").putArray("traceId");
        ids.forEach(terms::add);
        body.putObject("aggs").putObject("traces").putObject("terms")
                .put("field", "traceId").put("size", ids.size());
        return body;
    }

    /** Counts of {@link #spanCounts} by the ids as given; ids without Spans are left out. */
    static Map<String, Integer> spanCountsOf(JsonNode response, Collection<String> traceIds) {
        Map<String, Integer> byId = new HashMap<>();
        for (JsonNode b : response.at("/aggregations/traces/buckets")) {
            byId.put(b.get("key").asString(), b.get("doc_count").asInt());
        }
        Map<String, Integer> out = new HashMap<>();
        for (String id : traceIds) {
            Integer n = byId.get(id.toLowerCase(Locale.ROOT));
            if (n != null && n > 0) {
                out.put(id, n);
            }
        }
        return out;
    }

    static Set<String> lowercased(Collection<String> ids) {
        Set<String> out = new LinkedHashSet<>();
        ids.forEach(id -> out.add(id.toLowerCase(Locale.ROOT)));
        return out;
    }

    /** Original attribute keys, ascending. */
    static ObjectNode attrNames(int termsSize) {
        ObjectNode body = aggregationOnly();
        ascendingTerms(body, "keys", SpanDocs.ATTR_KEYS, termsSize);
        return body;
    }

    static SortedSet<String> attrNamesOf(JsonNode response) {
        SortedSet<String> out = new TreeSet<>();
        for (JsonNode b : response.at("/aggregations/keys/buckets")) {
            out.add(b.get("key").asString());
        }
        return out;
    }

    /** {@code "<v>\t<k>"} buckets of the normalised key, ascending; at most {@code min(limit, termsSize)}. */
    static ObjectNode attrValues(String key, int limit, int termsSize) {
        ObjectNode body = aggregationOnly();
        ascendingTerms(body, "values", SpanDocs.ATTR_INDEX + "." + SpanDocs.normaliseKey(key),
                Math.min(limit, termsSize));
        return body;
    }

    /** Values of the buckets whose key part is {@code key} (other keys normalise alike), ascending, at most limit. */
    static List<String> attrValuesOf(JsonNode response, String key, int limit) {
        String k = key.replace('\t', ' ');
        TreeSet<String> values = new TreeSet<>();
        for (JsonNode b : response.at("/aggregations/values/buckets")) {
            String v = b.get("key").asString();
            int tab = v.indexOf('\t');
            if (tab >= 0 && v.substring(tab + 1).equals(k)) {
                values.add(v.substring(0, tab));
            }
        }
        List<String> out = new ArrayList<>(limit < values.size() ? limit : values.size());
        for (String v : values) {
            if (out.size() == limit) {
                break;
            }
            out.add(v);
        }
        return out;
    }

    /** The page of a {@link #search} response: at most {@code limit} Spans, {@code more} from the extra hit. */
    static SpanPage page(JsonNode response, SpanQuery q) {
        List<Span> spans = new ArrayList<>();
        boolean more = false;
        for (JsonNode hit : response.at("/hits/hits")) {
            if (spans.size() == q.limit()) {
                more = true;
                break;
            }
            spans.add(SpanDocs.fromSource(hit.get("_source"), q.withPayload()));
        }
        return new SpanPage(spans, more);
    }

    // ---- plumbing ----

    private static ObjectNode aggregationOnly() {
        ObjectNode body = NODES.objectNode();
        body.put("track_total_hits", false);
        body.put("size", 0);
        return body;
    }

    private static void newestFirst(ObjectNode body) {
        body.putArray("sort").addObject().putObject("seq").put("order", "desc");
    }

    private static ArrayNode filters(ObjectNode body) {
        return body.putObject("query").putObject("bool").putArray("filter");
    }

    private static void term(ArrayNode filters, String field, String value) {
        filters.addObject().putObject("term").put(field, value);
    }

    private static void ascendingTerms(ObjectNode body, String name, String field, int size) {
        body.putObject("aggs").putObject(name).putObject("terms")
                .put("field", field).put("size", size)
                .putObject("order").put("_key", "asc");
    }
}
