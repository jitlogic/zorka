package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.web.Durations;
import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.UiProperties.FilterDef;
import com.jitlogic.zico.collector.Span;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the filter bar shows, with every link computed in Java so that each {@code href} is the canonical
 * {@link ConsoleUrls#listUrl} of the changed parameters (and plain navigation works without JavaScript).
 *
 * @param errors     the errors-only toggle; {@code active} when it is on
 * @param presets    the relative time ranges
 * @param customOpen the custom range is active
 * @param min        the minimum duration menu
 * @param menus      one menu per filter definition
 * @param chips      every active parameter
 * @param clearAll   link removing all chips; null with fewer than 2 chips
 * @param search     hidden fields of the search form around its {@code q} field
 * @param custom     hidden fields of the custom range form around its {@code from}/{@code to} fields
 * @param text       current value of the search field
 */
public record FilterBar(Link errors, List<Link> presets, boolean customOpen, Menu min, List<Menu> menus,
                        List<Chip> chips, String clearAll, Form search, Form custom, String text) {

    /** A navigation target; {@code active} marks the current choice. */
    public record Link(String label, String href, boolean active) {
    }

    /** A dropdown: the attribute it filters on (null for the minimum duration), its summary label and its items. */
    public record Menu(String attr, String label, List<Link> items) {
    }

    /** An active parameter and the link that removes it. */
    public record Chip(String label, String removeHref) {
    }

    public record Field(String name, String value) {
    }

    /** Hidden fields of a form, those before and those after its own fields, in canonical query order. */
    public record Form(List<Field> before, List<Field> after) {
    }

    static final List<Preset> PRESETS = List.of(new Preset("15m", Duration.ofMinutes(15)),
            new Preset("1h", Duration.ofHours(1)), new Preset("6h", Duration.ofHours(6)),
            new Preset("24h", Duration.ofHours(24)));

    static final List<Duration> MIN_DURATIONS = List.of(Duration.ofMillis(10), Duration.ofMillis(100),
            Duration.ofMillis(500), Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(15),
            Duration.ofMinutes(1));

    private static final DateTimeFormatter MINUTES =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    record Preset(String label, Duration since) {
    }

    /** Placeholder value of a form's own field, set only to learn its position in the query string. */
    private static final String OWN = "own";

    /**
     * @param params the current filters (the {@code offset}/{@code limit} are ignored)
     * @param defs   the configured filter menus
     * @param values the values to offer in each menu, as {@code TraceStore.attrValues} returns them
     */
    public static FilterBar of(SpanQueryParams params, List<FilterDef> defs, Map<FilterDef, List<String>> values) {
        SpanQueryParams p = params.withoutOffset().withoutLimit();
        Link errors = new Link("Errors only",
                ConsoleUrls.listUrl(p.withErrorsOnly(!p.errorsOnly())), p.errorsOnly());
        List<Link> presets = new ArrayList<>();
        for (Preset preset : PRESETS) {
            presets.add(new Link(preset.label(), ConsoleUrls.listUrl(p.withSince(preset.since())),
                    preset.since().equals(p.since())));
        }
        List<Chip> chips = chips(p);
        return new FilterBar(errors, presets, p.from() != null || p.to() != null, minMenu(p),
                attrMenus(p, defs, values), chips, chips.size() >= 2 ? ConsoleUrls.listUrl(SpanQueryParams.EMPTY) : null,
                form(p.withText(OWN), Set.of("q")), form(p.withFrom(Instant.EPOCH).withTo(Instant.EPOCH),
                Set.of("from", "to")), p.text() != null ? p.text() : "");
    }

    private static Menu minMenu(SpanQueryParams p) {
        List<Link> items = new ArrayList<>();
        items.add(new Link("any", ConsoleUrls.listUrl(p.withoutMinDuration()), p.minDuration() == null));
        for (Duration d : MIN_DURATIONS) {
            items.add(new Link(Durations.text(d), ConsoleUrls.listUrl(p.withMinDuration(d)), d.equals(p.minDuration())));
        }
        String active = p.minDuration() != null ? Durations.text(p.minDuration()) : null;
        return new Menu(null, active != null ? "min: " + active : "min", items);
    }

    private static List<Menu> attrMenus(SpanQueryParams p, List<FilterDef> defs, Map<FilterDef, List<String>> values) {
        List<Menu> menus = new ArrayList<>();
        for (FilterDef def : defs) {
            String current = p.attrs().get(def.attr());
            List<Link> items = new ArrayList<>();
            items.add(new Link("all", ConsoleUrls.listUrl(p.withoutAttr(def.attr())), current == null));
            List<String> offered = new ArrayList<>(values.getOrDefault(def, List.of()));
            if (current != null && !offered.contains(current)) {
                offered.add(0, current);
            }
            for (String v : offered) {
                items.add(new Link(v, ConsoleUrls.listUrl(p.withAttr(def.attr(), v)), v.equals(current)));
            }
            menus.add(new Menu(def.attr(), current != null ? def.description() + ": " + current : def.description(), items));
        }
        return menus;
    }

    private static List<Chip> chips(SpanQueryParams p) {
        List<Chip> chips = new ArrayList<>();
        if (p.traceId() != null) {
            chips.add(new Chip("trace: " + p.traceId(), ConsoleUrls.listUrl(p.withoutTraceId())));
        }
        if (p.spanId() != null) {
            chips.add(new Chip("span: " + Span.hex(p.spanId()),
                    ConsoleUrls.listUrl(p.withoutSpanId())));
        }
        if (p.rootsOnly()) {
            chips.add(new Chip("roots only", ConsoleUrls.listUrl(p.withoutRootsOnly())));
        }
        if (p.errorsOnly()) {
            chips.add(new Chip("errors only", ConsoleUrls.listUrl(p.withoutErrorsOnly())));
        }
        if (p.minDuration() != null) {
            chips.add(new Chip("≥ " + Durations.text(p.minDuration()), ConsoleUrls.listUrl(p.withoutMinDuration())));
        }
        if (p.since() != null) {
            chips.add(new Chip("last " + sinceText(p.since()), ConsoleUrls.listUrl(p.withoutSince())));
        }
        if (p.from() != null || p.to() != null) {
            chips.add(new Chip(range(p.from(), p.to()), ConsoleUrls.listUrl(p.withoutFrom().withoutTo())));
        }
        if (p.text() != null) {
            chips.add(new Chip("search: \"" + p.text() + "\"", ConsoleUrls.listUrl(p.withoutText())));
        }
        p.attrs().forEach((k, v) -> chips.add(new Chip(k + ": " + v, ConsoleUrls.listUrl(p.withoutAttr(k)))));
        return chips;
    }

    private static String sinceText(Duration since) {
        for (Preset preset : PRESETS) {
            if (preset.since().equals(since)) {
                return preset.label();
            }
        }
        return Durations.text(since);
    }

    private static String range(Instant from, Instant to) {
        return (from != null ? MINUTES.format(from) : "…") + " – " + (to != null ? MINUTES.format(to) : "…") + " UTC";
    }

    /**
     * The hidden fields of a form: the parameters of {@code withOwn}'s canonical query string, decoded, split into
     * those before and those after the form's {@code own} fields. {@code withOwn} has the own fields set (to any
     * value), so {@link SpanQueryParams#toQueryString()} itself says where they go.
     */
    private static Form form(SpanQueryParams withOwn, Set<String> own) {
        List<Field> before = new ArrayList<>();
        List<Field> after = new ArrayList<>();
        boolean past = false;
        for (String pair : withOwn.toQueryString().split("&")) {
            int eq = pair.indexOf('=');
            String name = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
            if (own.contains(name)) {
                past = true;
            } else {
                (past ? after : before).add(
                        new Field(name, URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)));
            }
        }
        return new Form(before, after);
    }
}
