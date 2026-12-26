package com.jitlogic.zico.app.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Search, span tree, single Span, Call Tree and Method Stats. */
@RestController
@RequestMapping(path = "/api", produces = "application/json")
class SpanApiController {

    private final ApiRequests requests;

    SpanApiController(ApiRequests requests) {
        this.requests = requests;
    }

    @GetMapping("/spans")
    void search(@RequestParam MultiValueMap<String, String> query, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        requests.answer("search", "api/spans", query, request, response);
    }

    @GetMapping("/traces/{traceId}")
    void trace(@PathVariable String traceId, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        requests.answer("trace", "api/traces/" + traceId, Map.of(), request, response);
    }

    @GetMapping("/traces/{traceId}/spans/{spanId}")
    void span(@PathVariable String traceId, @PathVariable String spanId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        requests.answer("span", spanPath(traceId, spanId), Map.of(), request, response);
    }

    @GetMapping("/traces/{traceId}/spans/{spanId}/tree")
    void tree(@PathVariable String traceId, @PathVariable String spanId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        requests.answer("tree", spanPath(traceId, spanId) + "/tree", Map.of(), request, response);
    }

    @GetMapping("/traces/{traceId}/spans/{spanId}/stats")
    void stats(@PathVariable String traceId, @PathVariable String spanId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        requests.answer("stats", spanPath(traceId, spanId) + "/stats", Map.of(), request, response);
    }

    private static String spanPath(String traceId, String spanId) {
        return "api/traces/" + traceId + "/spans/" + spanId;
    }
}
