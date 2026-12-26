package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.ConsoleHttp;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.console.Console;
import com.jitlogic.zico.console.ConsoleRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The reading requests of the JSON API, answered by the {@link Console} and timed under channel {@code api}. */
@Component
class ApiRequests {

    private final Console console;
    private final UserTimer timer;

    ApiRequests(Console console, UserTimer timer) {
        this.console = console;
        this.timer = timer;
    }

    /**
     * @param action the timer's {@code action} when the console throws
     * @param path   below the mount, decoded
     */
    void answer(String action, String path, Map<String, List<String>> query, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        ConsoleRequest wanted = ConsoleHttp.wanted(request, path, query, null);
        ConsoleHttp.send(timer.recordAnswer("api", action, () -> console.handle(wanted)), request, response);
    }
}
