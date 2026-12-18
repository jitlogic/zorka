package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zico.collector.extract.MethodCall;
import com.jitlogic.zico.collector.extract.MethodStats;
import com.jitlogic.zico.collector.extract.SpanNode;
import com.jitlogic.zico.collector.extract.SpanTrees;
import com.jitlogic.zico.store.files.FilesStore;
import com.jitlogic.zico.store.files.SpanJson;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParameterException;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Shows one Trace of a files Store directory: its Spans, or the Call Tree or Method Stats of one Span. */
@Command(name = "show", mixinStandardHelpOptions = true, sortOptions = false,
        description = "Show a Trace (--spans), or the Call Tree (--tree) or Method Stats (--stats) of one Span. "
                + "Exit 0: found, 1: not found, 2: error.")
final class ShowCommand extends ToolCommand {

    private static final Pattern TRACE_ID = Pattern.compile("(?:[0-9a-fA-F]{16}|[0-9a-fA-F]{32})");
    private static final Pattern SPAN_ID = Pattern.compile("[0-9a-fA-F]{1,16}");
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /** At most one of the three views. */
    static final class View {
        @Option(names = "--spans", description = "The Spans of the Trace as a tree (default without <spanId>)")
        boolean spans;
        @Option(names = "--tree", description = "The Call Tree of one Span (default with <spanId>)")
        boolean tree;
        @Option(names = "--stats", description = "The Method Stats of one Span's Call Tree")
        boolean stats;
    }

    @Option(names = "--dir", required = true, paramLabel = "<dir>", description = "Store directory (read only)")
    Path dir;

    @Parameters(index = "0", paramLabel = "<traceId>", description = "Trace ID (16 or 32 hex digits)")
    String traceId;

    @Parameters(index = "1", arity = "0..1", paramLabel = "<spanId>", description = "Span ID (1-16 hex digits)")
    String spanId;

    @ArgGroup(exclusive = true)
    View view;

    @Option(names = "--format", paramLabel = "<fmt>", defaultValue = "json",
            description = "json (default) or table; one of: ${COMPLETION-CANDIDATES}")
    OutputFormat format;

    @Override
    public Integer call() {
        if (!TRACE_ID.matcher(traceId).matches()) {
            throw new ParameterException(spec.commandLine(), "<traceId> must be 16 or 32 hex digits: " + traceId);
        }
        if (spanId != null && !SPAN_ID.matcher(spanId).matches()) {
            throw new ParameterException(spec.commandLine(), "<spanId> must be 1-16 hex digits: " + spanId);
        }
        boolean spansView = view != null && view.spans;
        boolean statsView = view != null && view.stats;
        if (spansView && spanId != null) {
            throw new ParameterException(spec.commandLine(), "--spans shows a whole Trace; drop <spanId>");
        }
        if (spanId == null && view != null && !spansView) {
            return callOfSingleRoot(statsView);
        }
        if (spanId == null) {
            return spans();
        }
        return callOf(Long.parseUnsignedLong(spanId, 16), statsView);
    }

    private List<Span> traceSpans(FilesStore store) {
        return store.search(SpanQuery.builder().traceId(traceId).limit(SpanQuery.MAX_LIMIT).build()).spans();
    }

    private int spans() {
        List<Span> spans;
        try (FilesStore store = FilesStore.readOnly(dir)) {
            spans = traceSpans(store);
        }
        if (spans.isEmpty()) {
            return 1;
        }
        List<SpanNode> tree = SpanTrees.of(spans);
        if (format == OutputFormat.table) {
            TableFormat.spans(TableFormat.flatten(tree), ZoneId.systemDefault()).forEach(out()::println);
            return 0;
        }
        ObjectNode doc = NODES.objectNode();
        doc.put("traceId", spans.get(0).traceId());
        doc.put("spanCount", spans.size());
        ArrayNode roots = doc.putArray("roots");
        Deque<Map.Entry<SpanNode, ObjectNode>> todo = new ArrayDeque<>();
        for (SpanNode r : tree) {
            todo.push(Map.entry(r, spanObject(r, roots)));
        }
        while (!todo.isEmpty()) {
            Map.Entry<SpanNode, ObjectNode> e = todo.pop();
            ArrayNode children = (ArrayNode) e.getValue().get("children");
            for (SpanNode c : e.getKey().children()) {
                todo.push(Map.entry(c, spanObject(c, children)));
            }
        }
        out().println(SpanJson.write(doc));
        return 0;
    }

    /** The Span node of {@code n}, with an empty {@code children}, added to {@code parent}. */
    private static ObjectNode spanObject(SpanNode n, ArrayNode parent) {
        ObjectNode o = SpanJson.spanNode(n.span(), false);
        o.putArray("children");
        parent.add(o);
        return o;
    }

    private int callOfSingleRoot(boolean stats) {
        long id;
        try (FilesStore store = FilesStore.readOnly(dir)) {
            List<Span> spans = traceSpans(store);
            if (spans.isEmpty()) {
                return 1;
            }
            List<Span> roots = spans.stream().filter(Span::isRoot).toList();
            if (roots.size() != 1) {
                List<Span> listed = roots.isEmpty() ? spans : roots;
                throw new IllegalStateException("trace " + traceId.toLowerCase(Locale.ROOT) + " has "
                        + (roots.isEmpty() ? "no root span; its spans" : roots.size() + " root spans") + ": "
                        + String.join(" ", listed.stream().map(s -> Span.hex(s.spanId())).toList())
                        + "; give a span id");
            }
            id = roots.get(0).spanId();
        }
        return callOf(id, stats);
    }

    private int callOf(long id, boolean stats) {
        Optional<Span> span;
        try (FilesStore store = FilesStore.readOnly(dir)) {
            span = store.get(traceId.toLowerCase(Locale.ROOT), id);
        }
        if (span.isEmpty()) {
            return 1;
        }
        MethodCall root = CallTrees.of(span.get());
        if (format == OutputFormat.table) {
            (stats ? TableFormat.stats(MethodStats.of(root)) : TableFormat.tree(root)).forEach(out()::println);
        } else if (stats) {
            ArrayNode a = NODES.arrayNode();
            for (MethodStats s : MethodStats.of(root)) {
                a.add(statsNode(s));
            }
            out().println(SpanJson.write(a));
        } else {
            out().println(SpanJson.write(SpanJson.callNode(root)));
        }
        return 0;
    }

    private static ObjectNode statsNode(MethodStats s) {
        ObjectNode n = NODES.objectNode();
        n.put("method", s.method());
        n.put("calls", s.calls());
        n.put("errors", s.errors());
        n.put("totalNs", s.totalNs());
        n.put("minNs", s.minNs());
        n.put("maxNs", s.maxNs());
        n.put("avgNs", s.avgNs());
        return n;
    }
}
