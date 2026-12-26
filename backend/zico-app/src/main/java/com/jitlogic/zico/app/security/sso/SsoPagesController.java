package com.jitlogic.zico.app.security.sso;

import com.jitlogic.zico.app.security.ConditionalOnSecurityMode;
import com.jitlogic.zico.app.security.SecurityMode;
import com.jitlogic.zico.app.security.UserNames;
import com.jitlogic.zico.app.web.PageShell;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** SSO Mode pages: "no access" for users without a role and "signed out" after logout or a failed sign-in. */
@Controller
@ConditionalOnSecurityMode(SecurityMode.SSO)
public class SsoPagesController {

    private final PageShell shell;

    SsoPagesController(PageShell shell) {
        this.shell = shell;
    }

    /**
     * Every HTTP method: the access-denied handler forwards here keeping the original request's method. Always 403.
     */
    @RequestMapping(SsoUiLogin.NO_ACCESS)
    public void noAccess(Authentication auth, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Map<String, Object> model = new HashMap<>();
        model.put("name", UserNames.display(auth));
        model.put("csrf", request.getAttribute(CsrfToken.class.getName()));
        shell.write(response, HttpStatus.FORBIDDEN, "No access", "no-access.jte", model);
    }

    /** After logout ({@code ?error}: after a failed sign-in); never signs in again by itself. */
    @GetMapping(SsoUiLogin.SIGNED_OUT)
    public void signedOut(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // ?error carries no value: only its presence matters
        boolean error = request.getParameterMap().containsKey("error");
        shell.write(response, HttpStatus.OK, error ? "Sign-in failed" : "Signed out", "signed-out.jte",
                Map.of("error", error));
    }
}
