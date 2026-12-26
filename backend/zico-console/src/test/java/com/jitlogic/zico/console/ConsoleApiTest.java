package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The JSON API of {@link Console} over a memory Store with {@link DemoData}: requests in, responses out. */
class ConsoleApiTest {

    private static final String SPAN =
            "api/traces/" + DemoData.ERROR_TRACE + "/spans/" + Span.hex(DemoData.ERROR_SPAN);
    private static final String TRACE = "api/traces/" + DemoData.DIST_TRACE;
    private static final String UNKNOWN_TRACE = "00000000000000000000000000000abc";
    private static final String NO_PAYLOAD_TRACE = "00feed00feed00feed00feed00feed00";

    private static final String JSON_TYPE = "application/json";
    private static final String PROBLEM_TYPE = "application/problem+json";
    private static final String TEXT = "text/plain;charset=UTF-8";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TraceStore STORE = new MemoryStore(new MemoryStoreConfig(64L << 20));

    private final Console console = console("/");

    private static Console console(String linkRoot) {
        return new Console(STORE, Clock.fixed(DemoData.SPECIALS.plusSeconds(60), ZoneOffset.UTC),
                new UiSettings(7, null, null), linkRoot, "/zico/js/htmx.min.js");
    }

    @BeforeAll
    static void loadDemoData() {
        DemoData.load(new AgentSessions(STORE, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC()));
    }

    private static ConsoleResponse handle(Console console, String method, String path, String query) {
        return console.handle(new ConsoleRequest(method, path, QueryStrings.decode(query), null, null));
    }

    private ConsoleResponse get(String path, String query) {
        return handle(console, "GET", path, query);
    }

    private static String body(ConsoleResponse response) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            response.writeTo(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private JsonNode json(String path, String query) {
        ConsoleResponse response = get(path, query);
        assertThat(response.status()).as(path).isEqualTo(200);
        return JSON.readTree(body(response));
    }

    @ParameterizedTest(name = "{0}?{1}")
    @CsvSource(delimiter = '|', value = {
        "api/spans                   | err=1 | search      | {\"spans\":[{\"traceId\":\"",
        "TRACE                       | ''    | trace       | \"spanCount\":4,\"services\":[\"backend\",\"frontend\"]",
        "SPAN                        | ''    | span        | \"exception\":{\"class\":\"java.io.IOException\"",
        "SPAN/tree                   | ''    | tree        | {\"method\":\"com.example.billing.PaymentService.charge()\"",
        "SPAN/stats                  | ''    | stats       | [{\"method\":\"com.example.billing.PaymentService.charge()\"",
        "api/attrs                   | ''    | attrs       | \"component\",\"db.query.text\"",
        "api/attrs/component/values  | ''    | attr-values | [\"amqp\",\"app\",\"async\"",
        "api/config/ui               | ''    | config      | {\"pageSize\":7,\"filterDefs\":["})
    void getAndHeadAnswerEveryPath(String path, String query, String action, String piece) {
        String resolved = path.replace("TRACE", TRACE).replace("SPAN", SPAN);
        for (String method : List.of("GET", "HEAD")) {
            ConsoleResponse response = handle(console, method, resolved, query);

            assertThat(response.status()).as(method).isEqualTo(200);
            assertThat(response.action()).as(method).isEqualTo(action);
            assertThat(response.headers()).as(method).containsExactly(Map.entry("Content-Type", JSON_TYPE));
        }
        assertThat(body(get(resolved, query))).contains(piece);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api/spans", "TRACE", "SPAN", "SPAN/tree", "SPAN/stats", "api/attrs",
        "api/attrs/component/values", "api/config/ui", "api/admin/rotate", "api/nope", "api/"})
    void anotherMethodIsNotAllowedBelowApiKnownPathOrNot(String path) {
        String resolved = path.replace("TRACE", TRACE).replace("SPAN", SPAN);
        for (String method : List.of("POST", "PUT", "DELETE", "OPTIONS", "get")) {
            ConsoleResponse response = handle(console, method, resolved, "");

            assertThat(response.status()).as(method).isEqualTo(405);
            assertThat(response.action()).as(method).isEqualTo("none");
            assertThat(response.headers()).as(method).containsOnly(Map.entry("Content-Type", TEXT),
                    Map.entry("Allow", "GET, HEAD"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"api/admin/rotate", "api/", "api/nope", "api/spans/", "api/traces", "api/traces/",
        "api/traces/a/", "api/traces/a/spans", "api/traces/a/spans/1/", "api/traces/a/spans/1/other", "api/attrs/",
        "api/attrs/key", "api/attrs//values", "api/attrs/a/b/values", "api/config", "api/config/ui/"})
    void anUnknownPathIsNotFound(String path) {
        for (String method : List.of("GET", "HEAD")) {
            ConsoleResponse response = handle(console, method, path, "");

            assertThat(response.status()).as(method).isEqualTo(404);
            assertThat(response.action()).as(method).isEqualTo("none");
            assertThat(response.headers()).as(method).containsExactly(Map.entry("Content-Type", TEXT));
            assertThat(body(response)).as(method).isEqualTo("Not found");
        }
    }

    // --- errors

    /** With a link root that starts with {@code /} and with a relative one: neither gives a field {@code instance}. */
    @ParameterizedTest(name = "{0}?{1}")
    @CsvSource(delimiter = '|', value = {
        "api/spans                  | min=x      | search      | min: invalid duration 'x'",
        "api/traces/xyz             | ''         | trace       | traceId: invalid trace ID 'xyz'",
        "api/traces/xyz/spans/1     | ''         | span        | traceId: invalid trace ID 'xyz'",
        "api/traces/xyz/spans/1/tree  | ''       | tree        | traceId: invalid trace ID 'xyz'",
        "api/traces/xyz/spans/1/stats | ''       | stats       | traceId: invalid trace ID 'xyz'",
        "api/attrs/component/values | limit=0    | attr-values | limit: must be an integer 1-10000, got '0'",
        "api/attrs/component/values | limit=1&limit=2 | attr-values | limit: must be an integer 1-10000, got '1,2'"})
    void aWrongParameterIsAProblemWithStatus400(String path, String query, String action, String detail) {
        for (String linkRoot : List.of("/", "./")) {
            ConsoleResponse response = handle(console(linkRoot), "GET", path, query);

            assertThat(response.status()).isEqualTo(400);
            assertThat(response.action()).isEqualTo(action);
            assertThat(response.headers()).containsExactly(Map.entry("Content-Type", PROBLEM_TYPE));
            assertThat(body(response)).isEqualTo(
                    "{\"detail\":\"" + detail + "\",\"status\":400,\"title\":\"Bad Request\"}");
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "''     | trace | trace 00000000000000000000000000000abc not found",
        "/spans/1       | span  | span 0000000000000001 of trace 00000000000000000000000000000abc not found",
        "/spans/1/tree  | tree  | span 0000000000000001 of trace 00000000000000000000000000000abc not found",
        "/spans/1/stats | stats | span 0000000000000001 of trace 00000000000000000000000000000abc not found"})
    void anUnknownIdIsAProblemWithStatus404(String below, String action, String detail) {
        for (String linkRoot : List.of("/", "./")) {
            ConsoleResponse response = handle(console(linkRoot), "GET", "api/traces/" + UNKNOWN_TRACE + below, "");

            assertThat(response.status()).isEqualTo(404);
            assertThat(response.action()).isEqualTo(action);
            assertThat(response.headers()).containsExactly(Map.entry("Content-Type", PROBLEM_TYPE));
            assertThat(body(response)).isEqualTo(
                    "{\"detail\":\"" + detail + "\",\"status\":404,\"title\":\"Not Found\"}");
        }
    }

    @Test
    void anUnreadableCallTreeIsThrownByHandle() {
        STORE.add(new Span(NO_PAYLOAD_TRACE, 1, 0, "http", 0, 1_000_000, 1, 1, 0, false, "a.B", "c", Map.of(), null,
                null));

        for (String below : List.of("/tree", "/stats")) {
            assertThatThrownBy(() -> get("api/traces/" + NO_PAYLOAD_TRACE + "/spans/1" + below, ""))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has no payload");
        }
    }

    // --- parameters

    @Test
    void theSearchTakesThePageSizeOfTheSettingsAndTheTimeOfTheClock() {
        JsonNode page = json("api/spans", "");

        assertThat(page.get("limit").asInt()).isEqualTo(7);
        assertThat(page.get("spans").size()).isEqualTo(7);
        assertThat(page.get("more").asBoolean()).isTrue();
        // the Spans from 15 s before the distributed Trace on; the one without payload is of 1970
        assertThat(json("api/spans", "since=75s&limit=100").get("spans").size()).isEqualTo(9);
    }

    @Test
    void valuesAreCutAtTheLimitWhichIs100WhenEmpty() {
        assertThat(json("api/attrs/component/values", "limit=3").size()).isEqualTo(3);
        assertThat(json("api/attrs/component/values", "limit=").size()).isEqualTo(DemoData.COMPONENTS.size());
        assertThat(json("api/attrs/url.path/values", "").size()).isPositive();
        assertThat(json("api/attrs/no such attribute/values", "").size()).isZero();
    }
}
