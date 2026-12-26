package com.jitlogic.zico.app.web;

import com.jitlogic.zico.console.Console;
import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * What zico-app adds around the console: the CSRF part of every page's {@code <head>}, and its own pages (sign-in),
 * whose templates hold the body only, in the console's frame.
 */
@Component
public class PageShell {

    private final TemplateEngine templates;
    private final Console console;

    PageShell(TemplateEngine templates, Console console) {
        this.templates = templates;
        this.console = console;
    }

    /**
     * {@code csrfMeta.jte} for the request at hand, empty without a CSRF token. It reads the token, which may create
     * the session, so it is called before the response is written.
     */
    public String headHtml() {
        return render("csrfMeta.jte", Map.of());
    }

    /** Answers with the page of {@code template}, the body, in the frame of the console's pages. */
    public void write(HttpServletResponse response, HttpStatus status, String title, String template,
            Map<String, Object> model) throws IOException {
        String html = console.layout(title, render(template, model), headHtml());
        response.setStatus(status.value());
        response.setContentType("text/html;charset=UTF-8");
        response.getOutputStream().write(html.getBytes(StandardCharsets.UTF_8));
    }

    private String render(String template, Map<String, Object> model) {
        StringOutput out = new StringOutput();
        templates.render(template, model, out);
        return out.toString();
    }
}
