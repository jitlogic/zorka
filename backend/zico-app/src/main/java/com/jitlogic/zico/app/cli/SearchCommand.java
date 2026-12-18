package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.store.files.FilesStore;
import com.jitlogic.zico.store.files.SpanJson;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;

/** Searches the Spans of a files Store directory. */
@Command(name = "search", mixinStandardHelpOptions = true, sortOptions = false,
        description = "Search a files Store directory; prints one Span per line, newest first. "
                + "Exit 0: found, 1: nothing found, 2: error.")
final class SearchCommand extends ToolCommand {

    private static final Pattern TRACE_ID = Pattern.compile("(?:[0-9a-fA-F]{16}|[0-9a-fA-F]{32})");

    @Option(names = "--dir", required = true, paramLabel = "<dir>", description = "Store directory (read only)")
    Path dir;

    @Option(names = "--trace", paramLabel = "<id>", description = "Trace ID (16 or 32 hex digits)")
    String trace;

    @Option(names = "--errors", description = "Only Spans in error")
    boolean errors;

    @Option(names = "--min-duration", paramLabel = "<dur>", converter = DurationArg.class,
            description = "Only Spans at least this long, e.g. 500ms, 90s, 1h")
    Duration minDuration;

    @Option(names = "--attr", paramLabel = "<k=v>", description = "Attribute equals value; repeatable, ANDed")
    Map<String, String> attrs;

    @Option(names = "--text", paramLabel = "<s>",
            description = "Case-insensitive substring of class.method or of an attribute key or value")
    String text;

    @Option(names = "--since", paramLabel = "<time>", converter = TimeArg.class,
            description = "Only Spans starting at or after this time: a duration ago (1h) or an ISO-8601 instant")
    Instant since;

    @Option(names = "--until", paramLabel = "<time>", converter = TimeArg.class,
            description = "Only Spans starting before this time: a duration ago (1h) or an ISO-8601 instant")
    Instant until;

    @Option(names = "--limit", paramLabel = "<n>", defaultValue = "100",
            description = "At most this many Spans, 1-10000 (default: ${DEFAULT-VALUE})")
    int limit;

    @Option(names = "--roots-only", description = "Only root Spans")
    boolean rootsOnly;

    @Option(names = "--format", paramLabel = "<fmt>", defaultValue = "json",
            description = "json (JSON lines, default) or table; one of: ${COMPLETION-CANDIDATES}")
    OutputFormat format;

    @Override
    public Integer call() {
        SpanQuery query = query();
        List<Span> spans;
        try (FilesStore store = FilesStore.readOnly(dir)) {
            spans = store.search(query).spans();
        }
        if (format == OutputFormat.table) {
            if (!spans.isEmpty()) {
                TableFormat.spans(spans.stream().map(s -> new TableFormat.SpanRow(s, 0)).toList(),
                        ZoneId.systemDefault()).forEach(out()::println);
            }
        } else {
            for (Span s : spans) {
                out().println(SpanJson.write(SpanJson.spanNode(s, false)));
            }
        }
        return spans.isEmpty() ? 1 : 0;
    }

    private SpanQuery query() {
        if (limit < 1 || limit > SpanQuery.MAX_LIMIT) {
            throw new ParameterException(spec.commandLine(), "--limit must be 1-" + SpanQuery.MAX_LIMIT + ": " + limit);
        }
        if (trace != null && !TRACE_ID.matcher(trace).matches()) {
            throw new ParameterException(spec.commandLine(), "--trace must be 16 or 32 hex digits: " + trace);
        }
        SpanQuery.Builder b = SpanQuery.builder().traceId(trace).errorsOnly(errors).rootsOnly(rootsOnly).text(text)
                .attrs(attrs).from(since).to(until).limit(limit);
        if (minDuration != null) {
            b.minDurationNs(nanos(minDuration));
        }
        return b.build();
    }

    private static long nanos(Duration d) {
        try {
            return d.toNanos();
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }
}
