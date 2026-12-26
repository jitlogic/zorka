package com.jitlogic.zico.app.api;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static com.jitlogic.zico.app.security.TestUsers.ALICE_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.Submission;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Call Tree of 10,000 levels, far beyond the nesting limits and the stack of code that calls itself once per level,
 * served through {@code /api/traces/{t}/spans/{s}/tree}, in its own memory Store.
 */
@SpringBootTest(properties = "zico.store.memory.max-size=65MB")
@AutoConfigureMockMvc
@Import(DeepCallTreeApiTest.LoadDeepTrace.class)
class DeepCallTreeApiTest {

    /** Call Tree levels, two JSON nesting levels each. */
    static final int LEVELS = 10_000;
    static final String TRACE = "dee9dee9dee9dee9dee9dee9dee9dee9";
    static final long SPAN = 0xdee90001L;
    static final String SESSION = "dee9dee9";

    /** Reads what the API writes, with a nesting limit of the reader's own above it. */
    static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(100_000).build())
            .build()).build();

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LoadDeepTrace {
        @Bean
        String deepTraceLoaded(AgentSessions sessions) throws Exception {
            // the test kit calls itself once per level when it encodes, so that gets a thread with a large stack
            FutureTask<Submission> encoded = new FutureTask<>(() -> new TraceBuilder(1).encode(deepTrace()));
            new Thread(null, encoded, "deep-trace", 256L << 20).start();
            List<IngestResult> results = RawDumpReplay.into(sessions, encoded.get().entries(SESSION, true));
            assertThat(results.get(results.size() - 1)).isEqualTo(IngestResult.accepted(1));
            return "loaded";
        }

        private static Call deepTrace() {
            Call leaf = Call.of("com.example.deep.Recursive", "level" + (LEVELS - 1), "()V").at(1_000, 1_000);
            Call c = leaf;
            for (int i = LEVELS - 2; i >= 1; i--) {
                c = Call.of("com.example.deep.Recursive", "level" + i, "()V").at(1_000, 1_000L * (LEVELS - i))
                        .child(c);
            }
            Call root = Call.of("com.example.deep.Recursive", "level0", "()V")
                    .begin("job", Instant.parse("2026-12-17T10:00:00Z").toEpochMilli())
                    .at(0, 1_000L * LEVELS)
                    .traceId(TRACE).spanId(SPAN)
                    .attr("component", "job")
                    .child(c);
            return root;
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void aCallTreeOfTenThousandLevelsIsServedWhole() throws Exception {
        MockHttpServletResponse r = mvc.perform(get("/api/traces/" + TRACE + "/spans/" + Span.hex(SPAN) + "/tree")
                .with(httpBasic(ALICE, ALICE_PASSWORD))).andReturn().getResponse();

        assertThat(r.getStatus()).isEqualTo(200);
        JsonNode node = JSON.readTree(r.getContentAsString());
        int levels = 1;
        while (node.get("children").size() == 1) {
            node = node.get("children").get(0);
            levels++;
        }
        assertThat(levels).isEqualTo(LEVELS);
        assertThat(node.get("method").asString()).isEqualTo("com.example.deep.Recursive.level" + (LEVELS - 1) + "()");
    }
}
