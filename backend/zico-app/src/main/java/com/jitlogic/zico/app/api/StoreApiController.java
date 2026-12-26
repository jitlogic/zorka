package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.TraceStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Attribute names and values, console configuration and admin actions. */
@RestController
@RequestMapping(path = "/api", produces = "application/json")
class StoreApiController {

    private final ApiRequests requests;
    private final TraceStore store;
    private final UserTimer timer;

    StoreApiController(ApiRequests requests, TraceStore store, UserTimer timer) {
        this.requests = requests;
        this.store = store;
        this.timer = timer;
    }

    @GetMapping("/attrs")
    void attrs(HttpServletRequest request, HttpServletResponse response) throws IOException {
        requests.answer("attrs", "api/attrs", Map.of(), request, response);
    }

    @GetMapping("/attrs/{key}/values")
    void attrValues(@PathVariable String key, @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        requests.answer("attr-values", "api/attrs/" + key + "/values", query, request, response);
    }

    @GetMapping("/config/ui")
    void config(HttpServletRequest request, HttpServletResponse response) throws IOException {
        requests.answer("config", "api/config/ui", Map.of(), request, response);
    }

    /** Starts a new storage segment; 409 when the Store has none. Needs {@code ADMIN} (security chain). */
    @PostMapping("/admin/rotate")
    Map<String, Object> rotate() {
        return timer.record("api", "rotate", () -> {
            try {
                store.rotate();
            } catch (UnsupportedOperationException e) {
                throw new RotateUnsupportedException(e);
            }
            return Map.of("rotated", true);
        });
    }
}
