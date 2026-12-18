package com.jitlogic.zico.app.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.RawDumpEntry;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** A Store that fails on {@code add}: the agent gets 500 with a JSON reason, never Spring's error page. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AgentInternalErrorTest.ThrowingStore.class)
class AgentInternalErrorTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class ThrowingStore {
        @Bean
        @Primary
        TraceStore throwingStore() {
            return new TraceStore() {
                private final TraceStore delegate = new MemoryStore(new MemoryStoreConfig(1024 * 1024));

                @Override
                public void add(Span span) {
                    throw new IllegalStateException("store is broken");
                }

                @Override
                public SpanPage search(SpanQuery query) {
                    return delegate.search(query);
                }

                @Override
                public Optional<Span> get(String traceId, long spanId) {
                    return delegate.get(traceId, spanId);
                }

                @Override
                public Map<String, Integer> spanCounts(Collection<String> traceIds) {
                    return delegate.spanCounts(traceIds);
                }

                @Override
                public SortedSet<String> attrNames() {
                    return delegate.attrNames();
                }

                @Override
                public List<String> attrValues(String key, int limit) {
                    return delegate.attrValues(key, limit);
                }

                @Override
                public StoreStatus status() {
                    return delegate.status();
                }
            };
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    MeterRegistry registry;

    @Test
    void aThrowingStoreGives500WithAJsonReason() throws Exception {
        AgentHttp http = new AgentHttp(port);
        List<RawDumpEntry> traces1 = Fixtures.traces1();
        RawDumpEntry agd = traces1.get(0);
        RawDumpEntry trc = traces1.get(1);
        long errors = registry.get("zico.agent").tag("endpoint", "trc").tag("outcome", "error").timer().count();

        assertThat(http.post(agd.uri(), AgentApiTest.firstValues(agd.headers()), agd.body()).status())
                .isEqualTo(202);
        AgentHttp.Reply reply = http.post(trc.uri(), AgentApiTest.firstValues(trc.headers()), trc.body());

        assertThat(reply.status()).isEqualTo(500);
        assertThat(reply.contentType()).startsWith("application/json");
        assertThat(reply.text()).isEqualTo("{\"reason\":\"internal error\"}");
        assertThat(registry.get("zico.agent").tag("endpoint", "trc").tag("outcome", "error").timer().count())
                .isEqualTo(errors + 1);
    }
}
