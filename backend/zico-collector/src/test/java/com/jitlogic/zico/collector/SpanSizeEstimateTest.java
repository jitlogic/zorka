package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.ExceptionSpec;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.assertj.core.data.Percentage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openjdk.jol.info.GraphLayout;

class SpanSizeEstimateTest {

    /** A Span with {@code attrs} attributes and {@code calls} Method Calls, produced through AgentSessions. */
    private static Span span(int attrs, int calls) {
        return span(attrs, calls, false);
    }

    private static Span span(int attrs, int calls, boolean exception) {
        Call root = Call.of("com.example.service.OrderService", "placeOrder", "(Lcom/example/Order;)V")
                .begin("http", 1_700_000_000_000L).at(0, 50_000_000);
        for (int i = 0; i < attrs; i++) {
            root.attr("attr.key." + i, "value-" + i + "-" + "x".repeat(i % 20));
        }
        for (int i = 1; i < calls; i++) {
            root.child(Call.of("com.example.dao.Dao" + (i % 13), "method" + (i % 31), "()V").at(i * 1000L, 500));
        }
        if (exception) {
            ExceptionSpec ex = ExceptionSpec.of("java.lang.IllegalStateException", "order rejected: no stock");
            for (int i = 0; i < 20; i++) {
                ex.frame("com.example.service.Frame" + i, "call" + i, "Frame" + i + ".java", 10 + i);
            }
            root.exception(ex);
        }
        RecordingStore store = new RecordingStore();
        AgentSessions sessions =
                new AgentSessions(store, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
        List<IngestResult> r = RawDumpReplay.into(sessions, new TraceBuilder(5).encode(root).entries("1", true));
        assertThat(r.get(r.size() - 1)).isEqualTo(IngestResult.accepted(1));
        Span s = store.spans().get(0);
        assertThat(s.recs()).isEqualTo(calls);
        assertThat(s.attrs()).hasSize(attrs);
        return s;
    }

    @ParameterizedTest(name = "{0} attrs, {1} Method Calls")
    @CsvSource({"0, 1", "5, 100", "50, 5000"})
    void estimateIsWithinTenPercentOfTheMeasuredHeapSize(int attrs, int calls) {
        Span s = span(attrs, calls);

        long measured = GraphLayout.parseInstance(s).totalSize();
        long estimate = s.sizeEstimate();

        assertThat((double) estimate).isCloseTo((double) measured, Percentage.withPercentage(10));
    }

    @Test
    void exceptionTextIsCounted() {
        Span s = span(5, 100, true);

        long measured = GraphLayout.parseInstance(s).totalSize();

        assertThat(s.exception().stack()).hasSize(20);
        assertThat((double) s.sizeEstimate()).isCloseTo((double) measured, Percentage.withPercentage(10));
    }
}
