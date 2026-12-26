package com.jitlogic.zico.app.security;

import com.jitlogic.zico.app.web.PageShell;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Local Mode login page; form processing and logout are Spring Security's ({@link LocalUiLogin}). */
@Controller
@ConditionalOnSecurityMode(SecurityMode.LOCAL)
public class LoginController {

    private final PageShell shell;

    LoginController(PageShell shell) {
        this.shell = shell;
    }

    @GetMapping(LocalUiLogin.LOGIN)
    public void login(HttpServletRequest request, CsrfToken csrf, HttpServletResponse response) throws IOException {
        // ?error and ?logout carry no value: only their presence matters
        shell.write(response, HttpStatus.OK, "Sign in", "login.jte", Map.of("csrf", csrf,
                "error", request.getParameterMap().containsKey("error"),
                "logout", request.getParameterMap().containsKey("logout")));
    }
}
