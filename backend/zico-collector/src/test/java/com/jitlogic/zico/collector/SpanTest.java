package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SpanTest {

    private static Span span(long parentId, Map<String, String> attrs, SpanPayload payload) {
        return new Span("t", 1, parentId, "http", 0, 0, 1, 1, 0, false, "C", "m", attrs, null, payload);
    }

    @Test
    void hexRendersTheUnsignedValueAsSixteenLowercaseDigits() {
        assertThat(Span.hex(0)).isEqualTo("0000000000000000");
        assertThat(Span.hex(0xABL)).isEqualTo("00000000000000ab");
        assertThat(Span.hex(-1)).isEqualTo("ffffffffffffffff");
        assertThat(Span.hex(0xdaa83481d3fa575dL)).isEqualTo("daa83481d3fa575d");
    }

    @Test
    void rootIsASpanWithoutParent() {
        assertThat(span(0, null, null).isRoot()).isTrue();
        assertThat(span(-5, null, null).isRoot()).isFalse();
    }

    @Test
    void attrsKeepOrderAndAreUnmodifiable() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("z", "1");
        attrs.put("a", "2");
        Span s = span(0, attrs, null);
        attrs.put("b", "3");

        assertThat(s.attrs()).containsExactly(Map.entry("z", "1"), Map.entry("a", "2"));
        assertThat(span(0, null, null).attrs()).isEmpty();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.attrs().put("q", "r"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void withPayloadReplacesOnlyThePayload() {
        CborPayload p = new CborPayload(new byte[] {1}, new byte[] {2});
        Span s = span(3, Map.of("k", "v"), p);

        Span stripped = s.withPayload(null);

        assertThat(stripped.payload()).isNull();
        assertThat(stripped.withPayload(p)).isEqualTo(s);
    }
}
