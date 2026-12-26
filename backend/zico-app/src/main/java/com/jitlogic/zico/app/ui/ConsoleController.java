package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.security.CsrfMeta;
import com.jitlogic.zico.app.security.UserNames;
import com.jitlogic.zico.app.web.PageShell;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.console.Console;
import com.jitlogic.zico.console.ConsoleRequest;
import com.jitlogic.zico.console.ConsoleResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The console page ({@code /}) and the Trace list's next rows ({@code /ui/spans}), both answered by the
 * {@link Console}. The answers go straight into the response, so any {@code Accept} header gets them.
 */
@Controller
class ConsoleController {

    private final Console console;
    private final AgentSessions sessions;
    private final PageShell shell;
    private final UserTimer timer;

    ConsoleController(Console console, AgentSessions sessions, PageShell shell, UserTimer timer) {
        this.console = console;
        this.sessions = sessions;
        this.shell = shell;
        this.timer = timer;
    }

    @GetMapping("/")
    void console(@RequestParam MultiValueMap<String, String> query, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        // the user and the head, which may create the session for the CSRF token, before the first byte is written
        ConsoleRequest.Page page = new ConsoleRequest.Page(user(), sessions.sessionCount(), shell.headHtml(), null);
        ConsoleRequest wanted = wanted(request, "", query, page);
        send(timer.recordAnswer("ui", "ui-page", () -> console.handle(wanted)), request, response);
    }

    @GetMapping("/ui/spans")
    void rows(@RequestParam MultiValueMap<String, String> query, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        ConsoleRequest wanted = wanted(request, "ui/spans", query, null);
        send(timer.recordAnswer("ui", "ui-rows", () -> console.handle(wanted)), request, response);
    }

    static ConsoleRequest wanted(HttpServletRequest request, String path, MultiValueMap<String, String> query,
            ConsoleRequest.Page page) {
        return new ConsoleRequest(request.getMethod(), path, query, request.getHeader("If-None-Match"), page);
    }

    static void send(ConsoleResponse answer, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        response.setStatus(answer.status());
        answer.headers().forEach(response::setHeader);
        if (!"HEAD".equals(request.getMethod())) {
            answer.writeTo(response.getOutputStream());
        }
    }

    private static ConsoleRequest.User user() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String name = UserNames.display(auth);
        if (name == null) {
            return null;
        }
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        CsrfToken csrf = CsrfMeta.current();
        return new ConsoleRequest.User(name, admin ? "ADMIN" : "USER", csrf != null ? csrf.getParameterName() : null,
                csrf != null ? csrf.getToken() : null);
    }
}
