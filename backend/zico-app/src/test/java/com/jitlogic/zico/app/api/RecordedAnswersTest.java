package com.jitlogic.zico.app.api;

import static com.jitlogic.zico.app.api.ApiControllerTest.ACTION_PATHS;
import static com.jitlogic.zico.app.api.ApiControllerTest.UNKNOWN_TRACE;
import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static com.jitlogic.zico.app.security.TestUsers.ALICE_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jitlogic.zico.app.DemoDataConfig;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.console.DemoData;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.json.JsonMapper;

/**
 * The answers of the reading JSON API, compared with recorded ones: status, content type and body, the body token by
 * token, so names and their order, types, strings and numbers by their text. One file per request: URL, status,
 * {@code Content-Type}, body. {@code -Dzico.record=true} writes the files instead of comparing them. No request
 * depends on the current time.
 */
@SpringBootTest(properties = "zico.store.memory.max-size=68MB")
@AutoConfigureMockMvc
@Import({DemoDataConfig.class, RecordedAnswersTest.LoadSpecialTrace.class})
class RecordedAnswersTest {

    private static final Path RECORDED = Path.of("src/test/resources/com/jitlogic/zico/app/api/recorded");
    private static final boolean RECORD = Boolean.getBoolean("zico.record");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String SPECIAL_TRACE = "5bec5bec5bec5bec5bec5bec5bec5bec";
    private static final long SPECIAL_SPAN = 0x5bec0001L;

    /** Quotes, backslash, line break, control characters, line separator, umlauts, an emoji and a closing tag. */
    private static final String SPECIAL = "\"quoted\" back\\slash line\nbreak tab\t \u0001 \u007f \u2028 "
            + "\u00e4\u00f6\u00fc\u00df \ud83d\ude00 </script>";

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    /** One more Trace with {@link #SPECIAL} in an attribute key and value, the method name and the exception. */
    @TestConfiguration(proxyBeanMethods = false)
    static class LoadSpecialTrace {
        @Bean
        String specialTraceLoaded(@Qualifier("demoDataLoaded") String demoData, AgentSessions sessions) {
            Call root = Call.of("com.example.special.Odd", SPECIAL, "()V")
                    .begin("http", DemoData.T0.plusSeconds(7200).toEpochMilli())
                    .at(0, 12_345_678L)
                    .traceId(SPECIAL_TRACE).spanId(SPECIAL_SPAN)
                    .attr("component", "http")
                    .attr("url.path", SPECIAL)
                    .attr("key " + SPECIAL, SPECIAL)
                    .exception(ExceptionSpec.of("java.lang.IllegalStateException", SPECIAL)
                            .frame("com.example.special.Odd", SPECIAL, "Odd.java", 7));
            List<IngestResult> results = RawDumpReplay.into(sessions,
                    new TraceBuilder(2).encode(root).entries("5bec5bec", true));
            assertThat(results.get(results.size() - 1)).isEqualTo(IngestResult.accepted(1));
            return "loaded";
        }
    }

    /** File name and URL of every recorded request. */
    static Stream<Arguments> requests() {
        String error = "/api/traces/" + DemoData.ERROR_TRACE + "/spans/";
        String distRoot = "/api/traces/" + DemoData.DIST_TRACE + "/spans/" + Span.hex(DemoData.DIST_ROOT_SPAN);
        String tree = "/api/traces/" + DemoData.TREE_TRACE + "/spans/" + Span.hex(DemoData.TREE_SPAN);
        String special = "/api/traces/" + SPECIAL_TRACE + "/spans/" + Span.hex(SPECIAL_SPAN);
        String values = "/api/attrs/component/values";
        return Stream.of(
                // one request per action
                Arguments.of("search", ACTION_PATHS.get("search")),
                Arguments.of("trace", ACTION_PATHS.get("trace")),
                Arguments.of("span", ACTION_PATHS.get("span")),
                Arguments.of("tree", ACTION_PATHS.get("tree")),
                Arguments.of("stats", ACTION_PATHS.get("stats")),
                Arguments.of("attrs", ACTION_PATHS.get("attrs")),
                Arguments.of("attr-values", ACTION_PATHS.get("attr-values")),
                Arguments.of("config", ACTION_PATHS.get("config")),
                // more good ones
                Arguments.of("search-filters", "/api/spans?a.local.service=backend&a.component=http&offset=1&limit=3"),
                Arguments.of("search-range", "/api/spans?from=2026-12-17T11:00:00Z&to=2026-12-17T11:00:03Z&min=100ms"),
                Arguments.of("search-empty", "/api/spans?q=nothing-matches-this"),
                Arguments.of("span-root", distRoot),
                Arguments.of("tree-wide", tree + "/tree"),
                Arguments.of("stats-wide", tree + "/stats"),
                Arguments.of("values-limit", values + "?limit=3"),
                Arguments.of("values-empty-limit", values + "?limit="),
                Arguments.of("values-unknown", "/api/attrs/no.such.attribute/values"),
                // special characters
                Arguments.of("special-span", special),
                Arguments.of("special-tree", special + "/tree"),
                // errors
                Arguments.of("404-trace", "/api/traces/" + UNKNOWN_TRACE),
                Arguments.of("404-span-of-unknown-trace", "/api/traces/" + UNKNOWN_TRACE + "/spans/1"),
                Arguments.of("404-span", error + "abc"),
                Arguments.of("404-tree", error + "abc/tree"),
                Arguments.of("404-stats", error + "abc/stats"),
                Arguments.of("400-trace-id", "/api/traces/xyz"),
                Arguments.of("400-trace-id-encoded", "/api/traces/x%20y"),
                Arguments.of("400-span-id", error + "xyz"),
                Arguments.of("400-search-limit", "/api/spans?limit=1001"),
                Arguments.of("400-values-limit-low", values + "?limit=0"),
                Arguments.of("400-values-limit-high", values + "?limit=10001"),
                Arguments.of("400-values-limit-twice", values + "?limit=1&limit=2"),
                Arguments.of("400-min", "/api/spans?min=x"),
                Arguments.of("400-since-and-from", "/api/spans?since=1h&from=2026-12-17T11:00:00Z"));
    }

    @Autowired
    MockMvc mvc;

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    void answersAsRecorded(String name, String url) throws Exception {
        // URI.create: the URL is sent as it is, not encoded once more
        MockHttpServletResponse r = mvc.perform(get(URI.create(url)).with(httpBasic(ALICE, ALICE_PASSWORD)))
                .andReturn().getResponse();
        Answer answer = new Answer(url, r.getStatus(), r.getContentType(), r.getContentAsByteArray());
        Path file = RECORDED.resolve(name + ".txt");
        if (RECORD) {
            Files.createDirectories(RECORDED);
            Files.write(file, answer.bytes());
            return;
        }
        Answer recorded = Answer.of(Files.readAllBytes(file));

        assertThat(answer.url()).as("URL").isEqualTo(recorded.url());
        assertThat(answer.status()).as("status").isEqualTo(recorded.status());
        assertThat(answer.contentType()).as("Content-Type").isEqualTo(recorded.contentType());
        assertThat(tokens(answer.body())).as("body").containsExactlyElementsOf(tokens(recorded.body()));
    }

    /** Each token of a JSON text as its JSON pointer, type and text. */
    private static List<String> tokens(byte[] json) {
        List<String> out = new ArrayList<>();
        try (JsonParser p = JSON.createParser(json)) {
            for (JsonToken t = p.nextToken(); t != null; t = p.nextToken()) {
                out.add(p.streamReadContext().pathAsPointer() + " " + t + " " + p.getString());
            }
        }
        return out;
    }

    private record Answer(String url, int status, String contentType, byte[] body) {

        static Answer of(byte[] file) {
            int[] ends = new int[3];
            for (int i = 0, at = 0; i < ends.length; i++, at++) {
                while (file[at] != '\n') {
                    at++;
                }
                ends[i] = at;
            }
            return new Answer(line(file, 0, ends[0]), Integer.parseInt(line(file, ends[0] + 1, ends[1])),
                    line(file, ends[1] + 1, ends[2]), Arrays.copyOfRange(file, ends[2] + 1, file.length));
        }

        private static String line(byte[] file, int from, int to) {
            return new String(file, from, to - from, StandardCharsets.UTF_8);
        }

        byte[] bytes() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write((url + "\n" + status + "\n" + contentType + "\n").getBytes(StandardCharsets.UTF_8));
            out.write(body);
            return out.toByteArray();
        }
    }
}
