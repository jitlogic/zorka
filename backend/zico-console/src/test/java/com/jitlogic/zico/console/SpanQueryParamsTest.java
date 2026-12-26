package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.SpanQuery;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class SpanQueryParamsTest {

    static final Instant NOW = Instant.parse("2026-12-17T14:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static SpanQueryParams parse(String query) {
        return SpanQueryParams.parse(QueryStrings.decode(query));
    }

    private static SpanQuery query(String query) {
        return parse(query).toQuery(CLOCK, 50);
    }

    // --- parse → SpanQuery

    @Test
    void emptyQueryMatchesEverythingWithTheDefaultPage() {
        SpanQuery q = query("");

        assertThat(q).isEqualTo(SpanQuery.builder().limit(50).build());
    }

    @Test
    void traceIsLowerCased() {
        assertThat(query("trace=D1D1D1D1D1D1D1D1D2D2D2D2D2D2D2D2").traceId())
                .isEqualTo("d1d1d1d1d1d1d1d1d2d2d2d2d2d2d2d2");
        assertThat(query("trace=00000000000000ab").traceId()).isEqualTo("00000000000000ab");
    }

    @Test
    void spanIsUnsignedHex() {
        assertThat(query("span=1f").spanId()).isEqualTo(0x1fL);
        assertThat(query("span=FFFFFFFFFFFFFFFE").spanId()).isEqualTo(-2L);
    }

    @Test
    void rootsAndErrFlags() {
        assertThat(query("roots=1").rootsOnly()).isTrue();
        assertThat(query("err=1").errorsOnly()).isTrue();
        assertThat(query("").rootsOnly()).isFalse();
        assertThat(query("").errorsOnly()).isFalse();
    }

    @Test
    void minIsADuration() {
        assertThat(query("min=250us").minDurationNs()).isEqualTo(250_000L);
        assertThat(query("min=2s").minDurationNs()).isEqualTo(2_000_000_000L);
    }

    @Test
    void sinceOpensTheRangeAtNowMinusTheValue() {
        SpanQuery q = query("since=1h");

        assertThat(q.from()).isEqualTo(Instant.parse("2026-12-17T13:00:00Z"));
        assertThat(q.to()).isNull();
    }

    @Test
    void fromAndToAreInstantsOrOffsetTimes() {
        SpanQuery q = query("from=2026-12-17T12:00:00Z&to=2026-12-17T15:30:00%2B01:00");

        assertThat(q.from()).isEqualTo(Instant.parse("2026-12-17T12:00:00Z"));
        assertThat(q.to()).isEqualTo(Instant.parse("2026-12-17T14:30:00Z"));
    }

    @Test
    void qIsTheTextSubstring() {
        assertThat(query("q=order+service").text()).isEqualTo("order service");
    }

    @Test
    void limitAndOffset() {
        SpanQuery q = query("limit=20&offset=40");

        assertThat(q.limit()).isEqualTo(20);
        assertThat(q.offset()).isEqualTo(40);
    }

    @Test
    void errMinAndAttributeFromTheReadableExample() {
        SpanQuery q = query("err=1&min=500ms&a.component=db");

        assertThat(q.errorsOnly()).isTrue();
        assertThat(q.minDurationNs()).isEqualTo(500_000_000L);
        assertThat(q.attrs()).isEqualTo(Map.of("component", "db"));
        assertThat(q.withPayload()).isFalse();
    }

    @Test
    void attributeKeyIsEverythingAfterThePrefix() {
        assertThat(query("a.local.service=backend").attrs()).isEqualTo(Map.of("local.service", "backend"));
    }

    @Test
    void emptyValuesAreAbsent() {
        assertThat(parse("trace=&span=&roots=&err=&min=&since=&from=&to=&q=&a.x=&limit=&offset="))
                .isEqualTo(parse(""));
    }

    @Test
    void unknownParamsAreIgnored() {
        assertThat(parse("err=1&sel=abc&tab=tree")).isEqualTo(parse("err=1"));
    }

    @Test
    void aRepeatedParamTakesTheLastValue() {
        assertThat(query("min=1s&min=2s").minDurationNs()).isEqualTo(2_000_000_000L);
    }

    @Test
    void zeroMinFiltersNothing() {
        assertThat(parse("min=0ms")).isEqualTo(parse(""));
    }

    @Test
    void resolvedPinsSinceToAnAbsoluteRange() {
        SpanQueryParams p = parse("err=1&since=15m").resolved(CLOCK);

        assertThat(p.since()).isNull();
        assertThat(p.from()).isEqualTo(Instant.parse("2026-12-17T13:45:00Z"));
        assertThat(p.to()).isEqualTo(NOW);
        assertThat(p.toQueryString()).isEqualTo("err=1&from=2026-12-17T13:45:00Z&to=2026-12-17T14:00:00Z");
    }

    // --- toQueryString

    @Test
    void toQueryStringUsesTheCanonicalOrder() {
        SpanQueryParams p = parse("offset=50&limit=20&a.z=1&a.b=2&q=x&to=2026-12-17T14:00:00Z"
                + "&from=2026-12-17T13:00:00Z&min=500ms&err=1&roots=1&span=1f"
                + "&trace=d1d1d1d1d1d1d1d1d2d2d2d2d2d2d2d2");

        assertThat(p.toQueryString()).isEqualTo("trace=d1d1d1d1d1d1d1d1d2d2d2d2d2d2d2d2&span=000000000000001f"
                + "&roots=1&err=1&min=500ms&from=2026-12-17T13:00:00Z&to=2026-12-17T14:00:00Z&q=x"
                + "&a.b=2&a.z=1&limit=20&offset=50");
    }

    @Test
    void toQueryStringPlacesSinceAfterMin() {
        assertThat(parse("since=1h&min=1s&q=a").toQueryString()).isEqualTo("min=1s&since=1h&q=a");
    }

    @Test
    void toQueryStringOmitsDefaultsAndEmptyValues() {
        assertThat(parse("roots=&err=&offset=0&min=0s&q=&sel=x").toQueryString()).isEmpty();
    }

    @Test
    void toQueryStringKeepsIsoTimesReadable() {
        assertThat(parse("from=2026-12-17T13:00:00.250Z").toQueryString()).isEqualTo("from=2026-12-17T13:00:00.250Z");
    }

    @Test
    void toQueryStringEncodesSpecialCharacters() {
        assertThat(parse("q=a%2Bb+c%26d").toQueryString()).isEqualTo("q=a%2Bb%20c%26d");
    }

    static Stream<Arguments> roundTrips() {
        return Stream.of(
                Arguments.of(SpanQueryParams.EMPTY),
                Arguments.of(SpanQueryParams.EMPTY.withText("order service")),
                Arguments.of(SpanQueryParams.EMPTY.withText("a&b=c")),
                Arguments.of(SpanQueryParams.EMPTY.withText("1+1=2")),
                Arguments.of(SpanQueryParams.EMPTY.withText("#hash?x/y:z")),
                Arguments.of(SpanQueryParams.EMPTY.withText("zażółć gęślą jaźń ✓")),
                Arguments.of(SpanQueryParams.EMPTY.withAttr("db.statement", "select * from t where a = '%x%'")),
                Arguments.of(SpanQueryParams.EMPTY.withAttr("weird key&=+", "v a+l&u=e#")),
                Arguments.of(SpanQueryParams.EMPTY.withErrorsOnly(true).withMinDuration(Duration.ofMillis(500))
                        .withAttr("component", "db")),
                Arguments.of(SpanQueryParams.EMPTY.withSince(Duration.ofHours(6)).withRootsOnly(true)),
                Arguments.of(SpanQueryParams.EMPTY.withFrom(Instant.parse("2026-12-17T13:00:00Z"))
                        .withTo(Instant.parse("2026-12-17T14:00:00.123Z"))),
                Arguments.of(SpanQueryParams.EMPTY.withTraceId("d1d1d1d1d1d1d1d1d2d2d2d2d2d2d2d2").withSpanId(-1L)),
                Arguments.of(SpanQueryParams.EMPTY.withLimit(1000).withOffset(150).withText("ü")));
    }

    @ParameterizedTest
    @MethodSource("roundTrips")
    void parseOfToQueryStringEqualsTheOriginal(SpanQueryParams p) {
        assertThat(SpanQueryParams.parse(QueryStrings.decode(p.toQueryString()))).isEqualTo(p);
    }

    @Test
    void valuesParseWouldDropOrCannotWriteAreNormalisedOnConstruction() {
        assertThat(SpanQueryParams.EMPTY.withAttr("x", "")).isEqualTo(SpanQueryParams.EMPTY);
        assertThat(SpanQueryParams.EMPTY.withAttr("", "v")).isEqualTo(SpanQueryParams.EMPTY);
        assertThat(SpanQueryParams.EMPTY.withSince(Duration.ZERO)).isEqualTo(SpanQueryParams.EMPTY);
        assertThat(SpanQueryParams.EMPTY.withOffset(-50)).isEqualTo(SpanQueryParams.EMPTY);
        assertThat(SpanQueryParams.EMPTY.withMinDuration(Duration.ofNanos(1500)).toQueryString()).isEqualTo("min=1us");
        assertThat(SpanQueryParams.EMPTY.withSince(Duration.ofNanos(999))).isEqualTo(SpanQueryParams.EMPTY);
    }

    static Stream<Arguments> normalisedRoundTrips() {
        return Stream.of(
                Arguments.of(SpanQueryParams.EMPTY.withAttr("x", "").withAttr("y", "1")),
                Arguments.of(SpanQueryParams.EMPTY.withSince(Duration.ZERO)),
                Arguments.of(SpanQueryParams.EMPTY.withOffset(-50)),
                Arguments.of(SpanQueryParams.EMPTY.withMinDuration(Duration.ofNanos(1500))),
                Arguments.of(SpanQueryParams.EMPTY.withSince(Duration.ofMillis(1).plusNanos(1))));
    }

    @ParameterizedTest
    @MethodSource("normalisedRoundTrips")
    void parseOfToQueryStringEqualsANormalisedInstance(SpanQueryParams p) {
        assertThat(SpanQueryParams.parse(QueryStrings.decode(p.toQueryString()))).isEqualTo(p);
    }

    @Test
    void valuesParseWouldRejectAreRejectedOnConstruction() {
        assertThatThrownBy(() -> SpanQueryParams.EMPTY.withLimit(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanQueryParams.EMPTY.withLimit(1001)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanQueryParams.EMPTY.withTraceId("xyz")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanQueryParams.EMPTY.withMinDuration(Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpanQueryParams.EMPTY.withSince(Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- with/without

    @Test
    void withAndWithoutChangeOneFieldAndLeaveTheOriginal() {
        SpanQueryParams p = parse("err=1&a.component=db&a.x=1");

        assertThat(p.withoutAttr("x").toQueryString()).isEqualTo("err=1&a.component=db");
        assertThat(p.withoutErrorsOnly().withAttr("component", "http").toQueryString()).isEqualTo("a.component=http&a.x=1");
        assertThat(p.withOffset(50).withLimit(10).toQueryString()).isEqualTo("err=1&a.component=db&a.x=1&limit=10&offset=50");
        assertThat(p.toQueryString()).isEqualTo("err=1&a.component=db&a.x=1");
    }

    @Test
    void sinceAndAbsoluteRangeReplaceEachOther() {
        SpanQueryParams p = parse("from=2026-12-17T13:00:00Z&to=2026-12-17T14:00:00Z");

        assertThat(p.withSince(Duration.ofMinutes(15)).toQueryString()).isEqualTo("since=15m");
        assertThat(parse("since=1h").withFrom(Instant.parse("2026-12-17T13:00:00Z")).toQueryString())
                .isEqualTo("from=2026-12-17T13:00:00Z");
    }

    // --- validation

    @ParameterizedTest
    @CsvSource({
        "min=5x, min",
        "since=0m, since",
        "since=1h&from=2026-12-17T13:00:00Z, since",
        "since=1h&to=2026-12-17T13:00:00Z, since",
        "limit=0, limit",
        "limit=1001, limit",
        "limit=ten, limit",
        "offset=-1, offset",
        "trace=xyz, trace",
        "trace=d1d1d1d1d1d1d1d1d2, trace",
        "span=12345678901234567, span",
        "span=xyz, span",
        "from=yesterday, from",
        "to=2026-13-01, to",
        "roots=yes, roots",
        "err=true, err"
    })
    void invalidValuesNameTheParam(String query, String param) {
        assertThatThrownBy(() -> parse(query))
                .isInstanceOfSatisfying(InvalidQueryParamException.class, e -> {
                    assertThat(e.param()).isEqualTo(param);
                    assertThat(e.getMessage()).startsWith(param + ": ");
                });
    }

    @Test
    void invalidDurationMessageQuotesTheValue() {
        assertThatThrownBy(() -> parse("min=x")).hasMessage("min: invalid duration 'x'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sel=3", "tab=tree", "sel=&tab="})
    void consoleParamsAreIgnored(String query) {
        assertThat(parse(query)).isEqualTo(SpanQueryParams.EMPTY);
    }
}
