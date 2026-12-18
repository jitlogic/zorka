package com.jitlogic.zico.app.api;

import com.jitlogic.zico.app.web.SpanQueryParams;
import com.jitlogic.zico.app.web.UiProperties;
import com.jitlogic.zico.app.web.UserTimer;
import com.jitlogic.zico.collector.TraceStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    static final int DEFAULT_VALUES_LIMIT = 100;
    static final int MAX_VALUES_LIMIT = 10_000;

    private final TraceStore store;
    private final UiProperties ui;
    private final UserTimer timer;

    StoreApiController(TraceStore store, UiProperties ui, UserTimer timer) {
        this.store = store;
        this.ui = ui;
        this.timer = timer;
    }

    @GetMapping("/attrs")
    List<String> attrs() {
        return timer.record("api", "attrs", () -> List.copyOf(store.attrNames()));
    }

    /** Distinct values of one attribute, sorted, the first {@code limit} (1-10000, default 100). */
    @GetMapping("/attrs/{key}/values")
    List<String> attrValues(@PathVariable String key, @RequestParam(required = false) String limit) {
        return timer.record("api", "attr-values", () -> {
            int n = limit == null || limit.isEmpty()
                    ? DEFAULT_VALUES_LIMIT
                    : SpanQueryParams.intParam("limit", limit, 1, MAX_VALUES_LIMIT);
            return store.attrValues(key, n);
        });
    }

    @GetMapping("/config/ui")
    Map<String, Object> config() {
        return timer.record("api", "config", () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pageSize", ui.pageSize());
            m.put("filterDefs", ui.filterDefs());
            m.put("traceTypes", ui.traceTypes());
            return m;
        });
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
