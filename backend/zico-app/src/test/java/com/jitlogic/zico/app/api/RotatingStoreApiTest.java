package com.jitlogic.zico.app.api;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static com.jitlogic.zico.app.security.TestUsers.ALICE_PASSWORD;
import static com.jitlogic.zico.app.security.TestUsers.BOB;
import static com.jitlogic.zico.app.security.TestUsers.BOB_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** {@code rotate} on a Store that can rotate, and the API's handling of other unsupported operations. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RotatingStoreApiTest.Config.class)
class RotatingStoreApiTest {

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        SegmentedStore segmentedStore() {
            return new SegmentedStore(new MemoryStore(new MemoryStoreConfig(16L << 20)));
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    SegmentedStore store;

    @Test
    void rotateAsAdminStartsANewSegment() throws Exception {
        int before = store.rotations.get();

        MockHttpServletResponse r = mvc.perform(post("/api/admin/rotate").with(httpBasic(BOB, BOB_PASSWORD)))
                .andReturn().getResponse();

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getContentType()).startsWith("application/json");
        assertThat(r.getContentAsString()).isEqualTo("{\"rotated\":true}");
        assertThat(store.rotations.get()).isEqualTo(before + 1);
    }

    @Test
    void anUnsupportedOperationOtherThanRotateIsNotA409() {
        assertThatThrownBy(() -> mvc.perform(get("/api/attrs").with(httpBasic(ALICE, ALICE_PASSWORD))))
                .hasRootCauseInstanceOf(UnsupportedOperationException.class);
    }

    /** A Store with segments: counts {@code rotate} calls; {@code attrNames} is not supported. */
    static final class SegmentedStore implements TraceStore {
        final TraceStore delegate;
        final AtomicInteger rotations = new AtomicInteger();

        SegmentedStore(TraceStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public void add(Span span) {
            delegate.add(span);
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
            throw new UnsupportedOperationException("attrNames");
        }

        @Override
        public List<String> attrValues(String key, int limit) {
            return delegate.attrValues(key, limit);
        }

        @Override
        public StoreStatus status() {
            return delegate.status();
        }

        @Override
        public void rotate() {
            rotations.incrementAndGet();
        }
    }
}
