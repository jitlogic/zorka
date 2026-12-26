package com.jitlogic.zico.app.security;

import com.jitlogic.zico.app.web.PageShell;
import com.jitlogic.zico.console.Console;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only endpoints in each filter chain, reporting who the request runs as. Not picked up by component scanning
 * in {@code @SpringBootTest}s ({@link TestComponent}); tests {@code @Import} it. Reused by OAUTH, JSON-API and
 * UI-LIST tests.
 */
@TestComponent
@RestController
public class SecurityProbeController {

    private final Console console;
    private final PageShell shell;

    SecurityProbeController(Console console, PageShell shell) {
        this.console = console;
        this.shell = shell;
    }

    @PostMapping("/agent/submit/probe")
    public ResponseEntity<Void> agent() {
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/api/probe")
    public Map<String, Object> api(Authentication auth) {
        return who(auth);
    }

    @GetMapping("/api/admin/probe")
    public Map<String, Object> apiAdmin(Authentication auth) {
        return who(auth);
    }

    @RequestMapping(path = "/probe/whoami", method = {
            org.springframework.web.bind.annotation.RequestMethod.GET,
            org.springframework.web.bind.annotation.RequestMethod.POST})
    public Map<String, Object> whoami(Authentication auth) {
        return who(auth);
    }

    /** A page in the console's frame: the CSRF part of the head, then {@value #PAGE_HEAD}. */
    @GetMapping(path = "/probe/page", produces = "text/html;charset=UTF-8")
    public String page() {
        return console.layout("Probe", "<p>probe</p>", shell.headHtml() + PAGE_HEAD);
    }

    public static final String PAGE_HEAD = "<meta name=\"probe-head\">";

    private static Map<String, Object> who(Authentication auth) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", auth == null ? null : auth.getName());
        result.put("authorities", auth == null ? List.of()
                : auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
        return result;
    }
}
