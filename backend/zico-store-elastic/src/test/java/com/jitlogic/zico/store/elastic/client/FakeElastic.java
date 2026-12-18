package com.jitlogic.zico.store.elastic.client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.AbstractClientHttpRequest;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * An in-memory stand-in for the part of the Elasticsearch REST API that {@link ElasticClient} uses, plugged in as
 * its Spring {@link ClientHttpRequestFactory}: no socket, no server. Requests run in the calling thread, one at a
 * time. Everything outside that subset (endpoint, method, query string, header, body key, query clause,
 * aggregation, option) answers HTTP 400 {@code fake_elastic_unsupported} and is recorded for
 * {@link #assertNoUnsupportedRequests()}, so a query the fake does not understand fails a test instead of passing
 * on wrong semantics. Elasticsearch's own errors (missing index, conflict, rejected document) are answered as
 * Elasticsearch does and are not recorded.
 */
public final class FakeElastic implements ClientHttpRequestFactory {

    /** The URL of the fake; {@code .invalid} never resolves, so a request that bypasses the fake fails. */
    public static final URI URL = URI.create("http://elastic.invalid:9200");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The only headers a request may carry (lower case); {@code Authorization} is not emulated. */
    private static final Set<String> HEADERS = Set.of("accept", "content-type", "content-length");

    private final List<String> requests = new ArrayList<>();
    private final List<String> unsupported = new ArrayList<>();

    /** A client of this fake: {@link #URL}, no auth, timeouts 1 s / 5 s (unused). */
    public ElasticClient client() {
        return new ElasticClient(
                new ElasticConfig(URL, null, null, null, null, false, Duration.ofSeconds(1), Duration.ofSeconds(5)),
                this);
    }

    /** {@code "METHOD path[?query]"} of every request so far, in order. */
    public synchronized List<String> requests() {
        return List.copyOf(requests);
    }

    /** @throws AssertionError listing the unsupported requests, if there was any */
    public synchronized void assertNoUnsupportedRequests() {
        if (!unsupported.isEmpty()) {
            throw new AssertionError("FakeElastic got unsupported requests:\n  " + String.join("\n  ", unsupported));
        }
    }

    @Override
    public ClientHttpRequest createRequest(URI uri, HttpMethod method) {
        return new Request(uri, method);
    }

    // ---- request handling ----

    /** Elasticsearch's answer: status and JSON body. */
    private record Reply(int status, JsonNode body) {}

    /** A request outside the supported subset. */
    private static final class Unsupported extends RuntimeException {
        Unsupported(String what) {
            super(what, null, false, false);
        }
    }

    /** An error Elasticsearch itself would answer. */
    private static final class EsError extends RuntimeException {
        final int status;
        final String type;

        EsError(int status, String type, String reason) {
            super(reason, null, false, false);
            this.status = status;
            this.type = type;
        }
    }

    private synchronized Reply handle(HttpMethod method, URI uri, HttpHeaders headers, byte[] body) {
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String query = uri.getRawQuery();
        requests.add(method + " " + path + (query != null ? "?" + query : ""));
        try {
            checkHeaders(headers);
            return route(method, path, query, headers, body);
        } catch (Unsupported u) {
            String line = method + " " + path;
            unsupported.add(line + (query != null ? "?" + query : "") + ": " + u.getMessage());
            return error(400, "fake_elastic_unsupported", line + ": " + u.getMessage());
        } catch (EsError e) {
            return error(e.status, e.type, e.getMessage());
        }
    }

    private static Reply error(int status, String type, String reason) {
        ObjectNode e = JSON.createObjectNode();
        e.putObject("error").put("type", type).put("reason", reason);
        e.put("status", status);
        return new Reply(status, e);
    }

    private static void checkHeaders(HttpHeaders headers) {
        for (String name : headers.headerNames()) {
            if (!HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                throw new Unsupported("header " + name);
            }
        }
        String accept = headers.getFirst(HttpHeaders.ACCEPT);
        if (accept == null || !accept.contains("application/json")) {
            throw new Unsupported("Accept is not application/json: " + accept);
        }
    }

    private Reply route(HttpMethod method, String path, String query, HttpHeaders headers, byte[] body) {
        String[] seg = path.equals("/") ? new String[0] : path.substring(1).split("/", -1);
        if (seg.length == 0 && method == HttpMethod.GET) {
            noQuery(query);
            noBody(headers, body);
            return info();
        }
        if (seg.length == 1 && seg[0].equals("_bulk") && method == HttpMethod.POST) {
            noQuery(query);
            return bulk(headers, body);
        }
        if (seg.length == 1 && !seg[0].startsWith("_")) {
            noQuery(query);
            if (method == HttpMethod.PUT) {
                return createIndex(seg[0], headers, body);
            }
            if (method == HttpMethod.DELETE) {
                noBody(headers, body);
                return deleteIndex(seg[0]);
            }
        }
        if (seg.length == 3 && seg[0].equals("_cat") && seg[1].equals("indices") && method == HttpMethod.GET) {
            if (!CAT_QUERY.equals(query)) {
                throw new Unsupported("query is not " + CAT_QUERY);
            }
            noBody(headers, body);
            return catIndices(seg[2]);
        }
        if (seg.length >= 2 && !seg[0].startsWith("_")) {
            switch (seg[1] + " " + method) {
                case "_search POST" -> {
                    if (seg.length == 2) {
                        noQuery(query);
                        return search(seg[0], headers, body);
                    }
                }
                case "_refresh POST" -> {
                    if (seg.length == 2) {
                        noQuery(query);
                        noBody(headers, body);
                        return refresh(seg[0]);
                    }
                }
                case "_stats GET" -> {
                    if (seg.length == 3 && seg[2].equals("docs,store")) {
                        noQuery(query);
                        noBody(headers, body);
                        return stats(seg[0]);
                    }
                }
                case "_forcemerge POST" -> {
                    if (seg.length == 2) {
                        if (query == null || !FORCEMERGE_QUERY.matcher(query).matches()) {
                            throw new Unsupported("query is not max_num_segments=N&wait_for_completion=false");
                        }
                        noBody(headers, body);
                        return forceMerge(seg[0]);
                    }
                }
                default -> {
                }
            }
        }
        throw new Unsupported("endpoint");
    }

    private static void noQuery(String query) {
        if (query != null) {
            throw new Unsupported("query string " + query);
        }
    }

    private static void noBody(HttpHeaders headers, byte[] body) {
        if (body.length > 0 || headers.getContentType() != null) {
            throw new Unsupported("unexpected request body");
        }
    }

    /** The JSON body of a request that needs one. */
    private static JsonNode jsonBody(HttpHeaders headers, byte[] body) {
        requireContentType(headers, "application", "json");
        if (body.length == 0) {
            throw new Unsupported("empty body");
        }
        try {
            return JSON.readTree(body);
        } catch (JacksonException e) {
            throw new Unsupported("body is not valid JSON");
        }
    }

    private static void requireContentType(HttpHeaders headers, String type, String subtype) {
        MediaType actual = headers.getContentType();
        if (actual == null || !actual.getType().equals(type) || !actual.getSubtype().equals(subtype)) {
            throw new Unsupported("Content-Type is not " + type + "/" + subtype + ": " + actual);
        }
    }

    private static Reply info() {
        ObjectNode n = JSON.createObjectNode();
        n.put("name", "fake-elastic");
        n.put("cluster_name", "fake");
        n.putObject("version").put("number", "9.6.0").put("build_flavor", "default");
        n.put("tagline", "You Know, for Search");
        return new Reply(200, n);
    }

    // ---- indexes ----

    private static final String CAT_QUERY = "format=json&bytes=b&h=index,health,status,docs.count,store.size";
    private static final Pattern FORCEMERGE_QUERY =
            Pattern.compile("max_num_segments=\\d+&wait_for_completion=false");

    /** What a created index may be called: not an expression, not starting with {@code -}, {@code +} or {@code _}. */
    private static final Pattern CONCRETE_NAME = Pattern.compile("[a-z0-9.][a-z0-9_.-]*");

    private static final Set<String> FIELD_TYPES =
            Set.of("keyword", "boolean", "date", "long", "object", "flattened", "wildcard", "binary");

    /** Index name order is the order of search ties. */
    private final TreeMap<String, Index> indexes = new TreeMap<>();
    private long ids;
    private long tasks;

    private record Field(String type, int ignoreAbove) {}

    private record Doc(String id, ObjectNode source, int bytes) {}

    private static final class Index {
        final String name;
        final int shards;
        final int replicas;
        final boolean strict;
        final Set<String> excludes;
        final Map<String, Field> fields;
        final List<Doc> docs = new ArrayList<>();
        long storeBytes;

        Index(String name, int shards, int replicas, boolean strict, Set<String> excludes, Map<String, Field> fields) {
            this.name = name;
            this.shards = shards;
            this.replicas = replicas;
            this.strict = strict;
            this.excludes = excludes;
            this.fields = fields;
        }
    }

    private static boolean isWildcard(String expr) {
        return expr.indexOf('*') >= 0;
    }

    /** The indexes of a one-name-or-pattern expression; a concrete name that does not exist is a 404. */
    private List<Index> resolve(String expr) {
        if (expr.isEmpty() || expr.contains(",") || expr.startsWith("-") || expr.startsWith("+")) {
            throw new Unsupported("index expression [" + expr + "]");
        }
        if (!isWildcard(expr)) {
            Index i = indexes.get(expr);
            if (i == null) {
                throw notFound(expr);
            }
            return List.of(i);
        }
        Pattern p = Pattern.compile(Arrays.stream(expr.split("\\*", -1)).map(Pattern::quote)
                .collect(Collectors.joining(".*")));
        return indexes.values().stream().filter(i -> p.matcher(i.name).matches()).toList();
    }

    private static EsError notFound(String name) {
        return new EsError(404, "index_not_found_exception", "no such index [" + name + "]");
    }

    private Reply createIndex(String name, HttpHeaders headers, byte[] body) {
        if (!CONCRETE_NAME.matcher(name).matches()) {
            throw new Unsupported("index name [" + name + "]");
        }
        JsonNode req = jsonBody(headers, body);
        int shards = 1;
        int replicas = 1;
        boolean strict = false;
        Set<String> excludes = new HashSet<>();
        Map<String, Field> fields = new HashMap<>();
        requireObject(req, "body");
        onlyKeys(req, "body", "settings", "mappings");
        JsonNode settings = req.get("settings");
        if (settings != null) {
            requireObject(settings, "settings");
            onlyKeys(settings, "settings", "number_of_shards", "number_of_replicas");
            shards = intOf(settings.get("number_of_shards"), "number_of_shards", 1, 1);
            replicas = intOf(settings.get("number_of_replicas"), "number_of_replicas", 0, 1);
        }
        JsonNode mappings = req.get("mappings");
        if (mappings != null) {
            requireObject(mappings, "mappings");
            onlyKeys(mappings, "mappings", "dynamic", "_source", "properties");
            JsonNode dynamic = mappings.get("dynamic");
            if (dynamic != null) {
                if (!dynamic.isString() || !dynamic.asString().equals("strict")) {
                    throw new Unsupported("mappings.dynamic " + dynamic);
                }
                strict = true;
            }
            JsonNode source = mappings.get("_source");
            if (source != null) {
                requireObject(source, "mappings._source");
                onlyKeys(source, "mappings._source", "excludes");
                excludes.addAll(exactNames(source.get("excludes"), "mappings._source.excludes"));
            }
            JsonNode props = mappings.get("properties");
            if (props != null) {
                requireObject(props, "mappings.properties");
                for (var e : props.properties()) {
                    fields.put(e.getKey(), field(e.getKey(), e.getValue()));
                }
            }
        }
        if (indexes.containsKey(name)) {
            throw new EsError(400, "resource_already_exists_exception", "index [" + name + "] already exists");
        }
        indexes.put(name, new Index(name, shards, replicas, strict, excludes, fields));
        ObjectNode n = JSON.createObjectNode();
        n.put("acknowledged", true).put("shards_acknowledged", true).put("index", name);
        return new Reply(200, n);
    }

    private static Field field(String name, JsonNode def) {
        String where = "mapping of [" + name + "]";
        requireObject(def, where);
        String type = def.path("type").isString() ? def.get("type").asString() : null;
        if (type == null || !FIELD_TYPES.contains(type)) {
            throw new Unsupported(where + ": type " + def.get("type"));
        }
        int ignoreAbove = -1;
        for (var p : def.properties()) {
            switch (p.getKey()) {
                case "type" -> { }
                case "ignore_above" -> {
                    if (!type.equals("keyword") && !type.equals("flattened")) {
                        throw new Unsupported(where + ": ignore_above on " + type);
                    }
                    ignoreAbove = intOf(p.getValue(), "ignore_above", 0, -1);
                }
                case "format" -> {
                    if (!type.equals("date") || !p.getValue().isString()
                            || !p.getValue().asString().equals("epoch_millis")) {
                        throw new Unsupported(where + ": format " + p.getValue());
                    }
                }
                case "enabled" -> {
                    if (!type.equals("object") || !p.getValue().isBoolean() || p.getValue().asBoolean()) {
                        throw new Unsupported(where + ": enabled " + p.getValue());
                    }
                }
                default -> throw new Unsupported(where + ": parameter " + p.getKey());
            }
        }
        if (type.equals("object") && !def.has("enabled")) {
            throw new Unsupported(where + ": object without enabled: false");
        }
        return new Field(type, ignoreAbove);
    }

    private static void requireObject(JsonNode n, String where) {
        if (n == null || !n.isObject()) {
            throw new Unsupported(where + " is not an object");
        }
    }

    private static void onlyKeys(JsonNode n, String where, String... allowed) {
        List<String> ok = List.of(allowed);
        for (String k : n.propertyNames()) {
            if (!ok.contains(k)) {
                throw new Unsupported(where + ": key " + k);
            }
        }
    }

    private static int intOf(JsonNode n, String what, int min, int dflt) {
        if (n == null) {
            return dflt;
        }
        if (!n.isIntegralNumber() || !n.canConvertToInt() || n.asInt() < min) {
            throw new Unsupported(what + " " + n);
        }
        return n.asInt();
    }

    /** Exact field names (no patterns) of an {@code excludes} array. */
    private static List<String> exactNames(JsonNode n, String where) {
        if (n == null || !n.isArray()) {
            throw new Unsupported(where + " is not an array");
        }
        List<String> out = new ArrayList<>();
        for (JsonNode e : n) {
            if (!e.isString() || e.asString().contains("*")) {
                throw new Unsupported(where + ": " + e);
            }
            out.add(e.asString());
        }
        return out;
    }

    private Reply deleteIndex(String name) {
        if (isWildcard(name)) {
            throw new Unsupported("index name [" + name + "]");
        }
        resolve(name);
        indexes.remove(name);
        return new Reply(200, JSON.createObjectNode().put("acknowledged", true));
    }

    private Reply catIndices(String expr) {
        ArrayNode rows = JSON.createArrayNode();
        for (Index i : resolve(expr)) {
            rows.addObject()
                    .put("index", i.name)
                    .put("health", i.replicas == 0 ? "green" : "yellow")
                    .put("status", "open")
                    .put("docs.count", Integer.toString(i.docs.size()))
                    .put("store.size", Long.toString(i.storeBytes));
        }
        return new Reply(200, rows);
    }

    private Reply stats(String expr) {
        if (isWildcard(expr)) {
            throw new Unsupported("index name [" + expr + "]");
        }
        long docs = 0;
        long bytes = 0;
        for (Index i : resolve(expr)) {
            docs += i.docs.size();
            bytes += i.storeBytes;
        }
        ObjectNode n = JSON.createObjectNode();
        ObjectNode all = n.putObject("_all");
        for (String part : List.of("primaries", "total")) {
            ObjectNode p = all.putObject(part);
            p.putObject("docs").put("count", docs);
            p.putObject("store").put("size_in_bytes", bytes);
        }
        return new Reply(200, n);
    }

    private Reply forceMerge(String expr) {
        if (isWildcard(expr)) {
            throw new Unsupported("index name [" + expr + "]");
        }
        resolve(expr);
        return new Reply(200, JSON.createObjectNode().put("task", "fake:" + (++tasks)));
    }

    private Reply refresh(String expr) {
        int shards = resolve(expr).stream().mapToInt(i -> i.shards).sum();
        ObjectNode n = JSON.createObjectNode();
        n.putObject("_shards").put("total", shards).put("successful", shards).put("failed", 0);
        return new Reply(200, n);
    }

    private Reply bulk(HttpHeaders headers, byte[] body) {
        requireContentType(headers, "application", "x-ndjson");
        String text = new String(body, StandardCharsets.UTF_8);
        if (text.isEmpty() || !text.endsWith("\n")) {
            throw new Unsupported("body is empty or does not end with a newline");
        }
        String[] lines = text.substring(0, text.length() - 1).split("\n", -1);
        if (lines.length % 2 != 0) {
            throw new Unsupported("an action line without a document line");
        }
        // parse everything first: a request outside the subset indexes nothing
        List<String> names = new ArrayList<>();
        List<ObjectNode> docs = new ArrayList<>();
        for (int i = 0; i < lines.length; i += 2) {
            names.add(actionIndex(lines[i]));
            JsonNode doc = line(lines[i + 1]);
            if (!doc.isObject()) {
                throw new Unsupported("a document that is not an object");
            }
            docs.add((ObjectNode) doc);
        }
        ObjectNode res = JSON.createObjectNode();
        ArrayNode items = res.putArray("items");
        boolean errors = false;
        for (int i = 0; i < docs.size(); i++) {
            String id = "fake-" + (++ids);
            ObjectNode item = items.addObject().putObject("index");
            item.put("_index", names.get(i)).put("_id", id);
            try {
                Index idx = indexes.get(names.get(i));
                if (idx == null) {
                    throw notFound(names.get(i));
                }
                validate(idx, id, docs.get(i));
                byte[] source = lines[2 * i + 1].getBytes(StandardCharsets.UTF_8);
                idx.docs.add(new Doc(id, docs.get(i), source.length));
                idx.storeBytes += source.length;
                item.put("status", 201).put("result", "created");
            } catch (EsError e) {
                errors = true;
                item.put("status", e.status);
                item.putObject("error").put("type", e.type).put("reason", e.getMessage());
            }
        }
        return new Reply(200, res.put("took", 0).put("errors", errors));
    }

    private static JsonNode line(String line) {
        try {
            return JSON.readTree(line);
        } catch (JacksonException e) {
            throw new Unsupported("a line that is not valid JSON");
        }
    }

    /** The {@code _index} of an action line {@code {"index":{"_index":"name"}}}; nothing else is accepted. */
    private static String actionIndex(String line) {
        JsonNode action = line(line);
        JsonNode op = action.get("index");
        if (!action.isObject() || action.size() != 1 || op == null || !op.isObject() || op.size() != 1
                || !op.path("_index").isString()) {
            throw new Unsupported("action line " + line);
        }
        String name = op.get("_index").asString();
        if (!CONCRETE_NAME.matcher(name).matches()) {
            throw new Unsupported("_index [" + name + "]");
        }
        return name;
    }

    /** Rejects a document the way Elasticsearch does: an unmapped field under strict, a value of the wrong type. */
    private static void validate(Index idx, String id, ObjectNode doc) {
        for (var e : doc.properties()) {
            Field f = idx.fields.get(e.getKey());
            if (f == null) {
                if (idx.strict) {
                    throw new EsError(400, "strict_dynamic_mapping_exception", "mapping set to strict, dynamic "
                            + "introduction of [" + e.getKey() + "] within [_doc] is not allowed");
                }
            } else if (!fits(f.type(), e.getValue())) {
                throw new EsError(400, "document_parsing_exception", "[1:1] failed to parse field [" + e.getKey()
                        + "] of type [" + f.type() + "] in document with id '" + id + "'");
            }
        }
    }

    /** Whether Elasticsearch accepts the value for the type; JSON null is accepted everywhere (as missing). */
    private static boolean fits(String type, JsonNode v) {
        if (v.isNull()) {
            return true;
        }
        return switch (type) {
            case "long", "date" -> isLong(v);
            case "boolean" -> v.isBoolean() || v.isString() && (v.asString().equals("true") || v.asString().equals("false"));
            case "keyword", "wildcard", "binary" -> {
                if (!v.isArray()) {
                    yield isScalar(v);
                }
                for (JsonNode e : v) {
                    if (!e.isNull() && !isScalar(e)) {
                        yield false;
                    }
                }
                yield true;
            }
            case "flattened" -> v.isObject();
            default -> true; // object, enabled: false
        };
    }

    private static boolean isScalar(JsonNode v) {
        return v.isString() || v.isNumber() || v.isBoolean();
    }

    private static boolean isLong(JsonNode v) {
        if (v.isIntegralNumber()) {
            return v.canConvertToLong();
        }
        if (v.isString()) {
            try {
                Long.parseLong(v.asString());
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return false;
    }

    // ---- search ----

    /** Elasticsearch's {@code index.max_result_window}. */
    private static final int WINDOW = 10_000;

    /** A field of an index as a query names it: a mapped top-level field, or one key of a flattened field. */
    private record Ref(String field, String type, int ignoreAbove, String key) {}

    /**
     * One filter clause, parsed: the field it names (null for {@code match_none}), the field types it supports
     * ({@code flatKey}: also one key of a flattened field), and its test, built once the field is resolved on an index.
     */
    private record Clause(String name, String field, Set<String> types, boolean flatKey,
            Function<Ref, Predicate<Doc>> test) {}

    private static final Clause MATCH_NONE = new Clause("match_none", null, Set.of(), false, r -> d -> false);

    private record SortKey(String field, boolean desc) {}

    private record TermsAgg(String name, String field, int size, boolean byKey) {}

    private record Hit(Index index, Doc doc, Comparable<?>[] keys) {}

    private static Ref ref(Index idx, String name) {
        Field f = idx.fields.get(name);
        if (f != null) {
            return new Ref(name, f.type(), f.ignoreAbove(), null);
        }
        for (int dot = name.indexOf('.'); dot > 0; dot = name.indexOf('.', dot + 1)) {
            Field parent = idx.fields.get(name.substring(0, dot));
            if (parent != null && parent.type().equals("flattened")) {
                return new Ref(name.substring(0, dot), "flattened", parent.ignoreAbove(), name.substring(dot + 1));
            }
        }
        return null;
    }

    /** The indexed text values of the document under the field: long ones are not indexed ({@code ignore_above}). */
    private static List<String> texts(Doc d, Ref r) {
        List<String> out = new ArrayList<>();
        for (JsonNode e : values(d, r)) {
            String t = e.asString();
            if (r.ignoreAbove() < 0 || t.length() <= r.ignoreAbove()) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<Long> longs(Doc d, Ref r) {
        List<Long> out = new ArrayList<>();
        for (JsonNode e : values(d, r)) {
            out.add(e.isString() ? Long.parseLong(e.asString()) : e.longValue());
        }
        return out;
    }

    /** The scalars under the field: the value, or the elements of an array; JSON null counts as missing. */
    private static List<JsonNode> values(Doc d, Ref r) {
        JsonNode v = d.source().get(r.field());
        if (r.key() != null) {
            v = v != null && v.isObject() ? v.get(r.key()) : null;
        }
        List<JsonNode> out = new ArrayList<>();
        if (v != null && v.isArray()) {
            v.forEach(out::add);
        } else if (v != null) {
            out.add(v);
        }
        out.removeIf(e -> e.isNull() || e.isContainer());
        return out;
    }

    private Reply search(String expr, HttpHeaders headers, byte[] body) {
        JsonNode req = jsonBody(headers, body);
        requireObject(req, "search body");
        onlyKeys(req, "search body", "query", "from", "size", "sort", "track_total_hits", "_source", "aggs");
        int from = intOf(req.get("from"), "from", 0, 0);
        int size = intOf(req.get("size"), "size", 0, 10);
        if ((long) from + size > WINDOW) {
            throw new Unsupported("from + size beyond " + WINDOW);
        }
        JsonNode track = req.get("track_total_hits");
        if (track != null && !(track.isBoolean() && !track.asBoolean())) {
            throw new Unsupported("track_total_hits " + track);
        }
        List<Clause> clauses = parseQuery(req.get("query"));
        List<SortKey> sorts = parseSort(req.get("sort"));
        Set<String> requestExcludes = new HashSet<>();
        if (req.has("_source")) {
            requireObject(req.get("_source"), "_source");
            onlyKeys(req.get("_source"), "_source", "excludes");
            requestExcludes.addAll(exactNames(req.get("_source").get("excludes"), "_source.excludes"));
        }
        List<TermsAgg> aggs = parseAggs(req.get("aggs"));

        List<Hit> hits = new ArrayList<>();
        Map<String, Map<String, Integer>> buckets = new LinkedHashMap<>();
        aggs.forEach(a -> buckets.put(a.name(), new HashMap<>()));
        for (Index idx : resolve(expr)) {
            List<Predicate<Doc>> filters = clauses.stream().map(c -> prepare(idx, c)).toList();
            List<Ref> sortRefs = sorts.stream().map(k -> sortRef(idx, k)).toList();
            List<Ref> aggRefs = aggs.stream().map(a -> aggRef(idx, a)).toList();
            for (Doc d : idx.docs) {
                if (filters.stream().allMatch(f -> f.test(d))) {
                    Comparable<?>[] keys = new Comparable<?>[sorts.size()];
                    for (int i = 0; i < keys.length; i++) {
                        keys[i] = sortValue(d, sortRefs.get(i), sorts.get(i).desc());
                    }
                    hits.add(new Hit(idx, d, keys));
                    for (int i = 0; i < aggs.size(); i++) {
                        for (String v : new HashSet<>(texts(d, aggRefs.get(i)))) {
                            buckets.get(aggs.get(i).name()).merge(v, 1, Integer::sum);
                        }
                    }
                }
            }
        }
        hits.sort(order(sorts));

        ObjectNode res = JSON.createObjectNode();
        res.put("took", 0).put("timed_out", false);
        ObjectNode h = res.putObject("hits");
        if (track == null) {
            h.putObject("total").put("value", hits.size()).put("relation", "eq");
        }
        ArrayNode page = h.putArray("hits");
        for (Hit hit : hits.subList(Math.min(from, hits.size()), Math.min(from + size, hits.size()))) {
            ObjectNode src = hit.doc().source().deepCopy();
            src.remove(hit.index().excludes);
            src.remove(requestExcludes);
            page.addObject().put("_index", hit.index().name).put("_id", hit.doc().id()).set("_source", src);
        }
        if (!aggs.isEmpty()) {
            ObjectNode out = res.putObject("aggregations");
            aggs.forEach(a -> out.set(a.name(), bucketsOf(a, buckets.get(a.name()))));
        }
        return new Reply(200, res);
    }

    private static ObjectNode bucketsOf(TermsAgg a, Map<String, Integer> counts) {
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        Comparator<Map.Entry<String, Integer>> byKey = Map.Entry.comparingByKey();
        sorted.sort(a.byKey() ? byKey : Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(byKey));
        ObjectNode n = JSON.createObjectNode();
        n.put("doc_count_error_upper_bound", 0);
        int rest = 0;
        ArrayNode buckets = JSON.createArrayNode();
        for (int i = 0; i < sorted.size(); i++) {
            if (i < a.size()) {
                buckets.addObject().put("key", sorted.get(i).getKey()).put("doc_count", sorted.get(i).getValue());
            } else {
                rest += sorted.get(i).getValue();
            }
        }
        n.put("sum_other_doc_count", rest);
        n.set("buckets", buckets);
        return n;
    }

    // -- parsing (the shape of the request, independent of any index) --

    private static List<Clause> parseQuery(JsonNode q) {
        if (q == null) {
            return List.of();
        }
        JsonNode only = single(q, "query");
        String kind = q.propertyNames().iterator().next();
        switch (kind) {
            case "match_all" -> {
                emptyObject(only, "match_all");
                return List.of();
            }
            case "match_none" -> {
                emptyObject(only, "match_none");
                return List.of(MATCH_NONE);
            }
            case "bool" -> {
                requireObject(only, "bool");
                onlyKeys(only, "bool", "filter");
                if (!only.path("filter").isArray()) {
                    throw new Unsupported("bool without a filter array");
                }
                List<Clause> out = new ArrayList<>();
                only.get("filter").forEach(c -> out.add(parseClause(c)));
                return out;
            }
            default -> throw new Unsupported("query " + kind);
        }
    }

    private static Clause parseClause(JsonNode c) {
        JsonNode body = single(c, "filter clause");
        String kind = c.propertyNames().iterator().next();
        if (kind.equals("match_none")) {
            emptyObject(body, "match_none");
            return MATCH_NONE;
        }
        if (!List.of("term", "terms", "range", "wildcard").contains(kind)) {
            throw new Unsupported("query clause " + kind);
        }
        JsonNode arg = single(body, kind);
        String field = body.propertyNames().iterator().next();
        switch (kind) {
            case "term" -> {
                if (!arg.isString() && !arg.isBoolean()) {
                    throw new Unsupported("term value " + arg);
                }
                Set<String> value = Set.of(arg.asString());
                return new Clause(kind, field, Set.of("keyword", "boolean", "wildcard"), true,
                        r -> d -> texts(d, r).stream().anyMatch(value::contains));
            }
            case "terms" -> {
                if (!arg.isArray()) {
                    throw new Unsupported("terms value " + arg);
                }
                Set<String> values = new HashSet<>();
                for (JsonNode e : arg) {
                    if (!e.isString()) {
                        throw new Unsupported("terms value " + e);
                    }
                    values.add(e.asString());
                }
                return new Clause(kind, field, Set.of("keyword"), true,
                        r -> d -> texts(d, r).stream().anyMatch(values::contains));
            }
            case "range" -> {
                requireObject(arg, "range");
                onlyKeys(arg, "range", "gte", "lt");
                if (arg.isEmpty()) {
                    throw new Unsupported("range without bounds");
                }
                Long gte = bound(arg.get("gte"));
                Long lt = bound(arg.get("lt"));
                return new Clause(kind, field, Set.of("long", "date"), false,
                        r -> d -> longs(d, r).stream()
                                .anyMatch(v -> (gte == null || v >= gte) && (lt == null || v < lt)));
            }
            default -> {
                requireObject(arg, "wildcard");
                onlyKeys(arg, "wildcard", "value", "case_insensitive");
                if (!arg.path("value").isString() || arg.has("case_insensitive") && !arg.get("case_insensitive").isBoolean()) {
                    throw new Unsupported("wildcard " + arg);
                }
                boolean lower = arg.path("case_insensitive").asBoolean(false);
                String value = arg.get("value").asString();
                Pattern pattern = wildcardPattern(lower ? value.toLowerCase(Locale.ROOT) : value);
                return new Clause(kind, field, Set.of("wildcard", "keyword"), true,
                        r -> d -> texts(d, r).stream()
                                .anyMatch(v -> pattern.matcher(lower ? v.toLowerCase(Locale.ROOT) : v).matches()));
            }
        }
    }

    /** {@code *} any run, {@code ?} one character, {@code \x} the literal x; the whole value. */
    private static Pattern wildcardPattern(String w) {
        StringBuilder re = new StringBuilder();
        int[] cps = w.codePoints().toArray();
        for (int i = 0; i < cps.length; i++) {
            if (cps[i] == '*') {
                re.append(".*");
            } else if (cps[i] == '?') {
                re.append('.');
            } else if (cps[i] == '\\') {
                if (++i == cps.length) {
                    throw new Unsupported("wildcard ending in a backslash");
                }
                re.append(Pattern.quote(new String(Character.toChars(cps[i]))));
            } else {
                re.append(Pattern.quote(new String(Character.toChars(cps[i]))));
            }
        }
        return Pattern.compile(re.toString(), Pattern.DOTALL);
    }

    private static Long bound(JsonNode n) {
        if (n == null) {
            return null;
        }
        if (!n.isIntegralNumber() || !n.canConvertToLong()) {
            throw new Unsupported("range bound " + n);
        }
        return n.longValue();
    }

    private static List<SortKey> parseSort(JsonNode n) {
        List<SortKey> out = new ArrayList<>();
        if (n == null) {
            return out;
        }
        if (!n.isArray()) {
            throw new Unsupported("sort is not an array");
        }
        for (JsonNode e : n) {
            JsonNode order = single(e, "sort entry");
            if (order.isObject()) {
                onlyKeys(order, "sort order", "order");
                order = order.path("order");
            }
            if (!order.isString() || !(order.asString().equals("asc") || order.asString().equals("desc"))) {
                throw new Unsupported("sort order " + order);
            }
            out.add(new SortKey(e.propertyNames().iterator().next(), order.asString().equals("desc")));
        }
        return out;
    }

    private static List<TermsAgg> parseAggs(JsonNode n) {
        List<TermsAgg> out = new ArrayList<>();
        if (n == null) {
            return out;
        }
        requireObject(n, "aggs");
        for (var e : n.properties()) {
            JsonNode terms = single(e.getValue(), "aggregation " + e.getKey());
            if (!e.getValue().has("terms")) {
                throw new Unsupported("aggregation " + e.getKey() + ": " + e.getValue().propertyNames());
            }
            onlyKeys(terms, "terms", "field", "size", "order");
            if (!terms.path("field").isString()) {
                throw new Unsupported("terms without a field");
            }
            boolean byKey = false;
            if (terms.has("order")) {
                JsonNode order = terms.get("order");
                if (!order.isObject() || order.size() != 1 || !order.path("_key").isString()
                        || !order.get("_key").asString().equals("asc")) {
                    throw new Unsupported("terms order " + order);
                }
                byKey = true;
            }
            out.add(new TermsAgg(e.getKey(), terms.get("field").asString(), intOf(terms.get("size"), "size", 1, 10), byKey));
        }
        return out;
    }

    /** The value of the only property of an object. */
    private static JsonNode single(JsonNode n, String where) {
        if (n == null || !n.isObject() || n.size() != 1) {
            throw new Unsupported(where + " is not an object with exactly one key");
        }
        return n.properties().iterator().next().getValue();
    }

    private static void emptyObject(JsonNode n, String where) {
        if (!n.isObject() || !n.isEmpty()) {
            throw new Unsupported(where + " with parameters");
        }
    }

    // -- evaluation (per index: field types decide what is supported) --

    private static boolean flatKey(Ref r) {
        return r.type().equals("flattened") && r.key() != null;
    }

    /** The test of a clause on one index; a clause on a field the index does not map matches nothing. */
    private static Predicate<Doc> prepare(Index idx, Clause c) {
        if (c.field() == null) {
            return c.test().apply(null);
        }
        Ref r = ref(idx, c.field());
        if (r == null) {
            return d -> false;
        }
        if (!c.types().contains(r.type()) && !(c.flatKey() && flatKey(r))) {
            throw new Unsupported(c.name() + " on " + r.type() + " field [" + c.field() + "]");
        }
        return c.test().apply(r);
    }

    private static Ref sortRef(Index idx, SortKey k) {
        Ref r = ref(idx, k.field());
        if (r == null || r.key() != null || !Set.of("long", "date", "keyword", "boolean").contains(r.type())) {
            throw new Unsupported("sort on " + (r == null ? "unmapped" : r.type()) + " field [" + k.field() + "]");
        }
        return r;
    }

    private static Ref aggRef(Index idx, TermsAgg a) {
        Ref r = ref(idx, a.field());
        if (r == null || !(r.type().equals("keyword") || flatKey(r))) {
            throw new Unsupported("terms aggregation on " + (r == null ? "unmapped" : r.type()) + " field [" + a.field() + "]");
        }
        return r;
    }

    /** The sort value: the smallest value ascending, the largest descending; null when there is none. */
    private static Comparable<?> sortValue(Doc d, Ref r, boolean desc) {
        List<? extends Comparable<?>> vs = r.type().equals("long") || r.type().equals("date") ? longs(d, r) : texts(d, r);
        @SuppressWarnings({"unchecked", "rawtypes"})
        Comparator<Comparable> cmp = Comparator.naturalOrder();
        return vs.stream().map(v -> (Comparable) v).min(desc ? cmp.reversed() : cmp).orElse(null);
    }

    /** Orders hits by the sort keys, missing last; {@code List.sort} is stable, so ties stay in index, then insertion order. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Comparator<Hit> order(List<SortKey> sorts) {
        return (a, b) -> {
            for (int i = 0; i < sorts.size(); i++) {
                Comparable x = a.keys()[i];
                Comparable y = b.keys()[i];
                if (x == null || y == null) {
                    if (x != y) {
                        return x == null ? 1 : -1;
                    }
                    continue;
                }
                int c = x.compareTo(y);
                if (c != 0) {
                    return sorts.get(i).desc() ? -c : c;
                }
            }
            return 0;
        };
    }

    // ---- the Spring side ----

    private final class Request extends AbstractClientHttpRequest {

        private final URI uri;
        private final HttpMethod method;
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();

        Request(URI uri, HttpMethod method) {
            this.uri = uri;
            this.method = method;
        }

        @Override
        public HttpMethod getMethod() {
            return method;
        }

        @Override
        public URI getURI() {
            return uri;
        }

        @Override
        protected OutputStream getBodyInternal(HttpHeaders headers) {
            return body;
        }

        @Override
        protected ClientHttpResponse executeInternal(HttpHeaders headers) {
            Reply r = handle(method, uri, headers, body.toByteArray());
            return new Response(r.status(), JSON.writeValueAsBytes(r.body()));
        }
    }

    private static final class Response implements ClientHttpResponse {

        private final int status;
        private final byte[] body;

        Response(int status, byte[] body) {
            this.status = status;
            this.body = body;
        }

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(status);
        }

        @Override
        public String getStatusText() {
            HttpStatus s = HttpStatus.resolve(status);
            return s != null ? s.getReasonPhrase() : "";
        }

        @Override
        public HttpHeaders getHeaders() {
            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            return h;
        }

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public void close() {
        }
    }
}
