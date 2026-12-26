package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.TraceStore;
import gg.jte.Content;
import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import gg.jte.TemplateException;
import gg.jte.output.StringOutput;
import gg.jte.output.WriterOutput;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The web console of zico and its JSON API behind one entry: {@link #handle} takes and gives JDK types and the records
 * beside it only, so the application around it needs no given web framework, servlet API or JSON library. It answers
 * {@code GET} and {@code HEAD} of these paths below the mount:
 *
 * <ul>
 * <li>{@code ""}: the whole page;</li>
 * <li>{@code ui/spans}: the next rows of the Trace list;</li>
 * <li>{@code ui/detail/<traceId>/<spanId>}: the detail pane of a Span;</li>
 * <li>{@code css/zico.css}, {@code js/zico.js}, {@code js/theme.js}, {@code js/htmx.min.js}: the files the pages
 * load;</li>
 * <li>{@code api/spans}, {@code api/traces/<traceId>}, {@code api/traces/<traceId>/spans/<spanId>} with
 * {@code /tree} and {@code /stats} below it, {@code api/attrs}, {@code api/attrs/<key>/values} and
 * {@code api/config/ui}: the JSON API.</li>
 * </ul>
 */
public final class Console {

    private static final String PACKAGE = "com.jitlogic.zico.console.tpl";
    private static final TemplateEngine TEMPLATES =
            TemplateEngine.createPrecompiled(null, ContentType.Html, Console.class.getClassLoader(), PACKAGE);

    private static final String HTML = "text/html;charset=UTF-8";
    private static final String TEXT = "text/plain;charset=UTF-8";
    private static final String CSS = "text/css;charset=UTF-8";
    private static final String SCRIPT = "text/javascript;charset=UTF-8";
    private static final String JSON = "application/json";
    private static final String PROBLEM_JSON = "application/problem+json";

    /** The static files, a fixed list: their content type by path, which is also their place below {@code static/}. */
    private static final Map<String, String> FILES = Map.of(
            "css/zico.css", CSS, "js/zico.js", SCRIPT, "js/theme.js", SCRIPT, "js/htmx.min.js", SCRIPT);

    private static final Pattern DETAIL = Pattern.compile("ui/detail/([^/]+)/([^/]+)");

    private final TracePages pages;
    private final DetailPane details;
    private final JsonApi api;
    private final String htmxUrl;

    /**
     * @param linkRoot where the console is mounted; not used yet: links start with {@code /}
     * @param htmxUrl  where the pages load htmx from
     */
    public Console(TraceStore store, Clock clock, UiSettings ui, String linkRoot, String htmxUrl) {
        SpanViews views = new SpanViews(ui, store);
        this.pages = new TracePages(store, views, ui, clock);
        this.details = new DetailPane(store, views);
        this.api = new JsonApi(store, views, ui, clock);
        this.htmxUrl = htmxUrl;
    }

    static TemplateEngine templates() {
        return TEMPLATES;
    }

    /**
     * Searches the Store and builds the view or the JSON value; rendering and writing are left to
     * {@link ConsoleResponse#writeTo}. Never null: 404 for an unknown path, 405 for another method than {@code GET} and
     * {@code HEAD} (below {@code api/} also for an unknown path), 400 for wrong parameters, in the JSON API 404 for an
     * unknown Trace or Span. There an unreadable Call Tree is thrown.
     */
    public ConsoleResponse handle(ConsoleRequest request) {
        String path = request.path();
        boolean reading = request.method().equals("GET") || request.method().equals("HEAD");
        if (path.startsWith("api/")) {
            return reading ? api(path, request.query()) : notAllowed();
        }
        String fileType = FILES.get(path);
        Matcher detail = DETAIL.matcher(path);
        boolean pane = detail.matches();
        if (!path.isEmpty() && !path.equals("ui/spans") && !pane && fileType == null) {
            return notFound();
        }
        if (!reading) {
            return notAllowed();
        }
        if (fileType != null) {
            return file(path, fileType);
        }
        if (pane) {
            return pane(detail.group(1), detail.group(2), request.query());
        }
        return path.isEmpty() ? page(request.query(), request.page()) : rows(request.query());
    }

    /**
     * A page of the application in the frame of the console's pages.
     *
     * @param bodyHtml printed as it is into {@code <body>}
     * @param headHtml printed as it is into {@code <head>}; may be null
     */
    public String layout(String title, String bodyHtml, String headHtml) {
        Content content = out -> out.writeContent(bodyHtml);
        Map<String, Object> model = new HashMap<>();
        model.put("title", title);
        model.put("content", content);
        model.put("headHtml", headHtml);
        model.put("htmxUrl", htmxUrl);
        StringOutput out = new StringOutput();
        TEMPLATES.render("layout.jte", model, out);
        return out.toString();
    }

    private ConsoleResponse page(Map<String, List<String>> query, ConsoleRequest.Page around) {
        ConsoleView.Page page = pages.page(query, around);
        Map<String, Object> model = new HashMap<>();
        model.put("page", page);
        model.put("headHtml", around.headHtml());
        model.put("htmxUrl", htmxUrl);
        model.put("notice", around.notice());
        // the only error among the rows' notices is a wrong parameter
        return html(page.rows().noticeError() ? 400 : 200, "ui-page", "console.jte", model);
    }

    private ConsoleResponse rows(Map<String, List<String>> query) {
        ConsoleView.Rows rows = pages.rows(query);
        return html(rows.noticeError() ? 400 : 200, "ui-rows", "console/rows.jte", Map.of("rows", rows));
    }

    private ConsoleResponse pane(String traceId, String spanId, Map<String, List<String>> query) {
        DetailView.Pane pane = details.pane(traceId, spanId, query);
        return html(pane.error() != null ? 400 : 200, "ui-" + pane.tab(), "detail/pane.jte", Map.of("pane", pane));
    }

    private ConsoleResponse api(String path, Map<String, List<String>> query) {
        JsonApi.Reply reply = api.answer(path, query);
        if (reply == null) {
            return notFound();
        }
        String type = reply.status() == 200 ? JSON : PROBLEM_JSON;
        return new Answer(reply.status(), reply.action(), Map.of("Content-Type", type),
                out -> JsonWriter.write(reply.body(), out));
    }

    private static ConsoleResponse html(int status, String action, String template, Map<String, Object> model) {
        return new Answer(status, action, Map.of("Content-Type", HTML), out -> {
            Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            try {
                TEMPLATES.render(template, model, new WriterOutput(writer));
            } catch (TemplateException e) {
                // while rendering jte wraps what the stream throws twice; the caller gets the stream's own exception
                if (e.getCause() instanceof UncheckedIOException failed) {
                    throw failed.getCause();
                }
                throw e;
            }
            writer.flush();
        });
    }

    private static ConsoleResponse file(String path, String type) {
        return new Answer(200, "static", Map.of("Content-Type", type), out -> {
            try (InputStream in = Objects.requireNonNull(Console.class.getResourceAsStream("static/" + path), path)) {
                in.transferTo(out);
            }
            out.flush();
        });
    }

    private static ConsoleResponse notFound() {
        return text(404, "Not found", Map.of("Content-Type", TEXT));
    }

    private static ConsoleResponse notAllowed() {
        return text(405, "Method not allowed", Map.of("Content-Type", TEXT, "Allow", "GET, HEAD"));
    }

    private static ConsoleResponse text(int status, String text, Map<String, String> headers) {
        return new Answer(status, "none", headers, out -> {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
        });
    }

    @FunctionalInterface
    private interface Body {
        void writeTo(OutputStream out) throws IOException;
    }

    private record Answer(int status, String action, Map<String, String> headers, Body body)
            implements ConsoleResponse {

        @Override
        public void writeTo(OutputStream out) throws IOException {
            body.writeTo(out);
        }
    }
}
