package com.jitlogic.zico.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.web.QueryStrings;
import com.jitlogic.zico.app.web.SpanQueryParams;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ConsoleUrlsTest {

    private static final String T = "d15d15d15d15d15dd15d15d15d15d15d";
    private static final String S = "000000000d150001";

    private static SpanQueryParams parse(String query) {
        return SpanQueryParams.parse(QueryStrings.decode(query));
    }

    @Test
    void listUrlIsTheSlashAndTheCanonicalQuery() {
        assertThat(ConsoleUrls.listUrl(SpanQueryParams.EMPTY)).isEqualTo("/");
        assertThat(ConsoleUrls.listUrl(parse("a.component=db&err=1&limit=5&offset=10")))
                .isEqualTo("/?err=1&a.component=db");
    }

    @Test
    void selectUrlAddsSelAndOnlyANonDefaultTab() {
        assertThat(ConsoleUrls.selectUrl(SpanQueryParams.EMPTY, T, S, null)).isEqualTo("/?sel=" + T + "." + S);
        assertThat(ConsoleUrls.selectUrl(parse("err=1"), T, S, "span")).isEqualTo("/?err=1&sel=" + T + "." + S);
        assertThat(ConsoleUrls.selectUrl(parse("err=1"), T, S, "tree"))
                .isEqualTo("/?err=1&sel=" + T + "." + S + "&tab=tree");
    }

    @Test
    void detailUrlAlwaysEndsWithTheTab() {
        assertThat(ConsoleUrls.detailUrl(SpanQueryParams.EMPTY, T, S, null))
                .isEqualTo("/ui/detail/" + T + "/" + S + "?tab=span");
        assertThat(ConsoleUrls.detailUrl(parse("err=1&offset=50"), T, S, "trace"))
                .isEqualTo("/ui/detail/" + T + "/" + S + "?err=1&tab=trace");
    }

    @Test
    void rowsUrlCarriesTheOffsetButNeverALimit() {
        assertThat(ConsoleUrls.rowsUrl(parse("err=1&limit=5"), 50, null)).isEqualTo("/ui/spans?err=1&offset=50");
    }

    @Test
    void rowsUrlPinsOnlyARelativeRange() {
        Instant at = Instant.parse("2026-12-17T10:00:00.123Z");
        assertThat(ConsoleUrls.rowsUrl(parse("since=1h&a.component=db"), 50, at))
                .isEqualTo("/ui/spans?since=1h&a.component=db&offset=50&at=2026-12-17T10:00:00.123Z");
        assertThat(ConsoleUrls.rowsUrl(parse("err=1"), 50, at)).isEqualTo("/ui/spans?err=1&offset=50");
    }
}
