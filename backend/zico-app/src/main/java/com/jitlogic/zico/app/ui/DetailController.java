package com.jitlogic.zico.app.ui;

import com.jitlogic.zico.app.web.ConsoleHttp;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.console.Console;
import com.jitlogic.zico.console.ConsoleRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** The console's detail pane ({@code /ui/detail/{traceId}/{spanId}}), answered by the {@link Console}. */
@Controller
class DetailController {

    private final Console console;
    private final UserTimer timer;

    DetailController(Console console, UserTimer timer) {
        this.console = console;
        this.timer = timer;
    }

    @GetMapping("/ui/detail/{traceId}/{spanId}")
    void detail(@PathVariable String traceId, @PathVariable String spanId,
            @RequestParam MultiValueMap<String, String> query, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        ConsoleRequest wanted = ConsoleHttp.wanted(request, "ui/detail/" + traceId + "/" + spanId, query, null);
        ConsoleHttp.send(timer.recordAnswer("ui", "ui-span", () -> console.handle(wanted)), request, response);
    }
}
