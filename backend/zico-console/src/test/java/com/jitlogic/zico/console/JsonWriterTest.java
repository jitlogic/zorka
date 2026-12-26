package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class JsonWriterTest {

    private static byte[] bytes(Object value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        JsonWriter.write(value, out);
        return out.toByteArray();
    }

    private static String json(Object value) throws IOException {
        return new String(bytes(value), StandardCharsets.UTF_8);
    }

    static Stream<Arguments> values() {
        return Stream.of(
                Arguments.of(null, "null"),
                Arguments.of("", "\"\""),
                Arguments.of("abc", "\"abc\""),
                Arguments.of(0, "0"),
                Arguments.of(Integer.MIN_VALUE, "-2147483648"),
                Arguments.of(Long.MAX_VALUE, "9223372036854775807"),
                Arguments.of(1.0, "1.0"),
                Arguments.of(-0.5, "-0.5"),
                Arguments.of(1.0E10, "1.0E10"),
                Arguments.of(true, "true"),
                Arguments.of(false, "false"),
                Arguments.of(List.of(), "[]"),
                Arguments.of(Map.of(), "{}"),
                Arguments.of(List.of(1, "a", true), "[1,\"a\",true]"),
                Arguments.of(Arrays.asList(null, null), "[null,null]"),
                Arguments.of(List.of(List.of(), Map.of(), List.of(List.of(1), 2)), "[[],{},[[1],2]]"));
    }

    @ParameterizedTest
    @MethodSource("values")
    void writesEachType(Object value, String expected) throws IOException {
        assertThat(json(value)).isEqualTo(expected);
    }

    @Test
    void writesTheFieldsInTheOrderOfTheMapWithItsNulls() throws IOException {
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("y", null);
        inner.put("x", List.of(Map.of("k", 1)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("z", 1);
        m.put("a", inner);
        m.put("m", null);

        assertThat(json(m)).isEqualTo("{\"z\":1,\"a\":{\"y\":null,\"x\":[{\"k\":1}]},\"m\":null}");
    }

    static Stream<Arguments> strings() {
        return Stream.of(
                Arguments.of("a\"b", "\"a\\\"b\""),
                Arguments.of("a\\b", "\"a\\\\b\""),
                Arguments.of("\b\t\n\f\r", "\"\\b\\t\\n\\f\\r\""),
                // U+0000, U+0001, U+000B and U+001F, the control characters without a short form
                Arguments.of(new String(new char[] {0, 1, 11, 31}), "\"\\u0000\\u0001\\u000B\\u001F\""),
                // lone surrogates: a high one at the end and before another character, a low one, a reversed pair
                Arguments.of("a" + (char) 0xd800, "\"a\\uD800\""),
                Arguments.of((char) 0xd800 + "a", "\"\\uD800a\""),
                Arguments.of((char) 0xdfff + "a", "\"\\uDFFFa\""),
                Arguments.of(new String(new char[] {0xde00, 0xd83d}), "\"\\uDE00\\uD83D\""));
    }

    @ParameterizedTest
    @MethodSource("strings")
    void escapesInValuesAndNames(String value, String expected) throws IOException {
        assertThat(json(value)).isEqualTo(expected);
        assertThat(json(Map.of(value, 1))).isEqualTo("{" + expected + ":1}");
    }

    @Test
    void writesAllOtherCharactersAsUtf8() throws IOException {
        // U+007F, U+2028, umlauts, an emoji (a surrogate pair), a closing tag and a slash
        String value = " " + (char) 0x7f + (char) 0x2028 + "äöüß" + Character.toString(0x1f600) + "</script>/";

        assertThat(bytes(value)).isEqualTo(("\"" + value + "\"").getBytes(StandardCharsets.UTF_8));
    }

    static Stream<Object> notJson() {
        return Stream.of(1.0f, (short) 1, 'c', new int[0], java.util.Set.of(), new StringBuilder("x"), Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Map.of(1, "a"), List.of(new Object()));
    }

    @ParameterizedTest
    @MethodSource("notJson")
    void anythingElseIsAnIllegalArgument(Object value) {
        assertThatThrownBy(() -> bytes(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void flushesTheStreamAndLeavesItOpen() throws IOException {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        AtomicBoolean closed = new AtomicBoolean();
        AtomicBoolean flushed = new AtomicBoolean();
        OutputStream out = new FilterOutputStream(sent) {
            @Override
            public void flush() throws IOException {
                flushed.set(true);
                super.flush();
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };

        JsonWriter.write(List.of(1), out);

        assertThat(sent.toString(StandardCharsets.UTF_8)).isEqualTo("[1]");
        assertThat(flushed).isTrue();
        assertThat(closed).isFalse();
    }

    @Test
    void nestingHasNoLimitAndNeedsNoStack() throws Exception {
        int levels = 100_000;
        List<Object> value = new ArrayList<>();
        for (int i = 1; i < levels; i++) {
            List<Object> outer = new ArrayList<>(1);
            outer.add(value);
            value = outer;
        }
        List<Object> deep = value;

        String written = SmallStack.call(() -> json(deep));

        assertThat(written).isEqualTo("[".repeat(levels) + "]".repeat(levels));
    }
}
