package com.jitlogic.zico.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.ui.FilterBar.Chip;
import com.jitlogic.zico.app.ui.FilterBar.Field;
import com.jitlogic.zico.app.ui.FilterBar.Link;
import com.jitlogic.zico.app.web.QueryStrings;
import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.UiProperties.FilterDef;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FilterBarTest {

    static final FilterDef COMPONENT = new FilterDef("component", "Component");
    static final FilterDef SERVICE = new FilterDef("local.service", "Service");

    private static SpanQueryParams parse(String query) {
        return SpanQueryParams.parse(QueryStrings.decode(query));
    }

    private static FilterBar bar(String query) {
        return FilterBar.of(parse(query), List.of(COMPONENT, SERVICE),
                Map.of(COMPONENT, List.of("db", "http"), SERVICE, List.of("backend", "frontend")));
    }

    private static List<String> hrefs(List<Link> links) {
        return links.stream().map(Link::href).toList();
    }

    @Test
    void withoutFiltersNothingIsActiveAndLinksAddOneParameter() {
        FilterBar bar = bar("");

        assertThat(bar.chips()).isEmpty();
        assertThat(bar.clearAll()).isNull();
        assertThat(bar.errors().active()).isFalse();
        assertThat(bar.errors().href()).isEqualTo("/?err=1");
        assertThat(hrefs(bar.presets())).containsExactly("/?since=15m", "/?since=1h", "/?since=6h", "/?since=1d");
        assertThat(bar.presets()).extracting(Link::label).containsExactly("15m", "1h", "6h", "24h");
        assertThat(bar.min().label()).isEqualTo("min");
        assertThat(hrefs(bar.min().items())).containsExactly("/", "/?min=10ms", "/?min=100ms", "/?min=500ms",
                "/?min=1s", "/?min=5s", "/?min=15s", "/?min=1m");
        assertThat(bar.menus()).hasSize(2);
        assertThat(bar.menus().get(0).label()).isEqualTo("Component");
        assertThat(hrefs(bar.menus().get(0).items())).containsExactly("/", "/?a.component=db", "/?a.component=http");
        assertThat(hrefs(bar.menus().get(1).items()))
                .containsExactly("/", "/?a.local.service=backend", "/?a.local.service=frontend");
    }

    @Test
    void activeFiltersBecomeChipsWhoseCrossRemovesOnlyThatFilter() {
        FilterBar bar = bar("err=1&min=500ms&a.component=db");

        assertThat(bar.chips()).containsExactly(
                new Chip("errors only", "/?min=500ms&a.component=db"),
                new Chip("≥ 500ms", "/?err=1&a.component=db"),
                new Chip("component: db", "/?err=1&min=500ms"));
        assertThat(bar.clearAll()).isEqualTo("/");
        assertThat(bar.errors().active()).isTrue();
        assertThat(bar.errors().href()).isEqualTo("/?min=500ms&a.component=db");
        assertThat(bar.min().label()).isEqualTo("min: 500ms");
        assertThat(bar.min().items()).filteredOn(Link::active).extracting(Link::label).containsExactly("500ms");
        assertThat(bar.menus().get(0).label()).isEqualTo("Component: db");
        assertThat(bar.menus().get(0).items()).filteredOn(Link::active).extracting(Link::label).containsExactly("db");
    }

    @Test
    void aSingleChipHasNoClearAllLink() {
        assertThat(bar("err=1").clearAll()).isNull();
    }

    @Test
    void timePresetsReplaceTheRangeAndMarkTheCurrentOne() {
        FilterBar bar = bar("err=1&since=1h");

        assertThat(hrefs(bar.presets())).containsExactly("/?err=1&since=15m", "/?err=1&since=1h",
                "/?err=1&since=6h", "/?err=1&since=1d");
        assertThat(bar.presets()).filteredOn(Link::active).extracting(Link::label).containsExactly("1h");
        assertThat(bar.chips()).extracting(Chip::label).containsExactly("errors only", "last 1h");
    }

    @Test
    void customRangeIsOneChipAndAPresetReplacesIt() {
        FilterBar bar = bar("from=2026-12-17T10:00:00Z&to=2026-12-17T11:30:00Z");

        assertThat(bar.customOpen()).isTrue();
        assertThat(bar.chips()).containsExactly(new Chip("2026-12-17 10:00 – 2026-12-17 11:30 UTC", "/"));
        assertThat(hrefs(bar.presets())).first().isEqualTo("/?since=15m");
    }

    @Test
    void offsetLimitAndSelectionNeverReachALink() {
        FilterBar bar = bar("err=1&offset=50&limit=10");

        assertThat(bar.errors().href()).isEqualTo("/");
        assertThat(hrefs(bar.presets())).first().isEqualTo("/?err=1&since=15m");
    }

    @Test
    void everyLinkIsCanonical() {
        FilterBar bar = bar("trace=" + "ab".repeat(8) + "&roots=1&err=1&min=1s&since=6h&q=a+b%26c&a.component=db"
                + "&a.local.service=backend");
        List<String> all = new java.util.ArrayList<>(hrefs(bar.presets()));
        all.add(bar.errors().href());
        bar.min().items().forEach(l -> all.add(l.href()));
        bar.menus().forEach(m -> m.items().forEach(l -> all.add(l.href())));
        bar.chips().forEach(c -> all.add(c.removeHref()));
        all.add(bar.clearAll());

        for (String href : all) {
            String query = href.contains("?") ? href.substring(href.indexOf('?') + 1) : "";
            assertThat(parse(query).toQueryString()).as(href).isEqualTo(query);
        }
    }

    @Test
    void searchFormKeepsTheOtherParametersAroundItsOwnField() {
        FilterBar bar = bar("err=1&min=1s&since=1h&q=timeout&a.component=db");

        assertThat(bar.text()).isEqualTo("timeout");
        assertThat(bar.search().before()).containsExactly(new Field("err", "1"), new Field("min", "1s"),
                new Field("since", "1h"));
        assertThat(bar.search().after()).containsExactly(new Field("a.component", "db"));
    }

    @Test
    void customRangeFormDropsTheRangeAndKeepsTheRest() {
        FilterBar bar = bar("err=1&since=1h&q=timeout&a.component=db");

        assertThat(bar.custom().before()).containsExactly(new Field("err", "1"));
        assertThat(bar.custom().after()).containsExactly(new Field("q", "timeout"), new Field("a.component", "db"));
    }

    @Test
    void formFieldsAreTheDecodedParametersInCanonicalOrder() {
        FilterBar bar = bar("trace=0123456789abcdef&span=1f&roots=1&min=1s&from=2026-12-17T10:00:00Z"
                + "&to=2026-12-17T11:00:00Z&q=a%2Bb%20c%26d&a.my%20key=x%2Fy");

        List<Field> ids = List.of(new Field("trace", "0123456789abcdef"), new Field("span", "000000000000001f"),
                new Field("roots", "1"), new Field("min", "1s"));
        assertThat(bar.search().before()).containsExactlyElementsOf(concat(ids,
                List.of(new Field("from", "2026-12-17T10:00:00Z"), new Field("to", "2026-12-17T11:00:00Z"))));
        assertThat(bar.search().after()).containsExactly(new Field("a.my key", "x/y"));
        assertThat(bar.custom().before()).containsExactlyElementsOf(ids);
        assertThat(bar.custom().after()).containsExactly(new Field("q", "a+b c&d"), new Field("a.my key", "x/y"));
    }

    private static List<Field> concat(List<Field> a, List<Field> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }

    @Test
    void anActiveAttributeValueMissingFromTheOfferedOnesIsStillListed() {
        FilterBar bar = bar("a.component=rare");

        assertThat(bar.menus().get(0).items()).extracting(Link::label).containsExactly("all", "rare", "db", "http");
        assertThat(bar.menus().get(0).items()).filteredOn(Link::active).extracting(Link::label).containsExactly("rare");
    }
}
