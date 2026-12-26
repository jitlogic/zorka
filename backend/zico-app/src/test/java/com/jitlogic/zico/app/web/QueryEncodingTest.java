package com.jitlogic.zico.app.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.console.SpanQueryParams;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriUtils;

/** The console's own query-string encoder against {@link UriUtils}, whose output it has to keep. */
class QueryEncodingTest {

    private static String springs(String s) {
        // encodeQueryParam leaves + raw, which servlet containers decode as a space
        return UriUtils.encodeQueryParam(s, UTF_8).replace("+", "%2B");
    }

    private static void assertEncodedAsBefore(String s) {
        assertThat(SpanQueryParams.EMPTY.withText(s).toQueryString()).as("U+%04X", s.codePointAt(0))
                .isEqualTo("q=" + springs(s));
    }

    @Test
    void everyCharacterIsEncodedAsBefore() {
        for (int c = 1; c <= 0x7ff; c++) {
            assertEncodedAsBefore(Character.toString(c));
        }
        // above two UTF-8 bytes, a surrogate pair, lone surrogates alone and beside characters to encode
        List.of("\u0800", "\u20ac", "\ufffd", "\uffff", "\ud83d\ude00", "\ud800", "a\udfff", "a b\ud800")
                .forEach(QueryEncodingTest::assertEncodedAsBefore);
    }

    @Test
    void attributeKeysAreEncodedLikeValues() {
        String key = "a.x y=z&+";

        assertThat(SpanQueryParams.EMPTY.withAttr("x y=z&+", "1+1").toQueryString())
                .isEqualTo(springs(key) + "=" + springs("1+1"));
    }
}
