package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SpanQueryTest {

    @Test
    void defaultsAreNoFiltersFirstFiftyWithoutPayload() {
        SpanQuery q = SpanQuery.builder().build();

        assertThat(q.limit()).isEqualTo(50);
        assertThat(q.offset()).isZero();
        assertThat(q.withPayload()).isFalse();
        assertThat(q.traceId()).isNull();
        assertThat(q.spanId()).isNull();
        assertThat(q.rootsOnly()).isFalse();
        assertThat(q.errorsOnly()).isFalse();
        assertThat(q.minDurationNs()).isZero();
        assertThat(q.from()).isNull();
        assertThat(q.to()).isNull();
        assertThat(q.text()).isNull();
        assertThat(q.attrs()).isEmpty();
    }

    @Test
    void limitOutsideOneToTenThousandIsRejected() {
        assertThatThrownBy(() -> SpanQuery.builder().limit(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanQuery.builder().limit(10_001)).isInstanceOf(IllegalArgumentException.class);
        assertThat(SpanQuery.builder().limit(10_000).build().limit()).isEqualTo(10_000);
        assertThat(SpanQuery.builder().limit(1).build().limit()).isEqualTo(1);
    }

    @Test
    void negativeOffsetIsRejected() {
        assertThatThrownBy(() -> SpanQuery.builder().offset(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorValidatesToo() {
        assertThatThrownBy(() -> new SpanQuery(null, null, false, false, 0, null, null, null, null, false, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpanQuery(null, null, false, false, 0, null, null, null, null, false, 5, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void traceIdIsLowercasedAndAttrsCopied() {
        Map<String, String> attrs = new HashMap<>(Map.of("a", "1"));
        SpanQuery q = SpanQuery.builder().traceId("ABCDEF0123456789").attrs(attrs).build();
        attrs.put("b", "2");

        assertThat(q.traceId()).isEqualTo("abcdef0123456789");
        assertThat(q.attrs()).containsExactly(Map.entry("a", "1"));
    }

    @Test
    void toBuilderKeepsEveryField() {
        SpanQuery q = SpanQuery.builder().traceId("ab").spanId(7L).rootsOnly(true).errorsOnly(true)
                .minDurationNs(5).text("x").withPayload(true).limit(3).offset(9).build();

        assertThat(q.toBuilder().build()).isEqualTo(q);
        assertThat(q.toBuilder().offset(10).build().offset()).isEqualTo(10);
    }
}
