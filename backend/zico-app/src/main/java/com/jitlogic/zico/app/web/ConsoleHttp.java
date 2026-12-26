package com.jitlogic.zico.app.web;

import com.jitlogic.zico.console.ConsoleRequest;
import com.jitlogic.zico.console.ConsoleResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the controllers in front of the console copy between a servlet request and response and the console's. */
public final class ConsoleHttp {

    /** Headers of the console that Spring Security writes here with values of its own, as on all of zico-app. */
    private static final Set<String> LEFT_OUT = Set.of(
            "Cache-Control", "X-Content-Type-Options", "X-Frame-Options", "Content-Security-Policy");

    private ConsoleHttp() {
    }

    /** The console's request: {@code path} below the mount, decoded, and {@code page} for a full page only. */
    public static ConsoleRequest wanted(HttpServletRequest request, String path, Map<String, List<String>> query,
            ConsoleRequest.Page page) {
        return new ConsoleRequest(request.getMethod(), path, query, request.getHeader("If-None-Match"), page);
    }

    public static void send(ConsoleResponse answer, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        response.setStatus(answer.status());
        answer.headers().forEach((name, value) -> {
            if (!LEFT_OUT.contains(name)) {
                response.setHeader(name, value);
            }
        });
        if (!"HEAD".equals(request.getMethod())) {
            answer.writeTo(response.getOutputStream());
        }
    }
}
