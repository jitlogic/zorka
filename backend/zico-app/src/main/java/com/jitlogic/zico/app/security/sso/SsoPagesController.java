package com.jitlogic.zico.app.security.sso;

import com.jitlogic.zico.app.security.ConditionalOnSecurityMode;
import com.jitlogic.zico.app.security.SecurityMode;
import com.jitlogic.zico.app.security.UserNames;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

/** SSO Mode pages: "no access" for users without a role and "signed out" after logout or a failed sign-in. */
@Controller
@ConditionalOnSecurityMode(SecurityMode.SSO)
public class SsoPagesController {

    /**
     * Every HTTP method: the access-denied handler forwards here keeping the original request's method. Always 403.
     */
    @RequestMapping(SsoUiLogin.NO_ACCESS)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String noAccess(Authentication auth, HttpServletRequest request, Model model) {
        model.addAttribute("name", UserNames.display(auth));
        model.addAttribute("csrf", request.getAttribute(CsrfToken.class.getName()));
        return "no-access";
    }

    /** After logout ({@code ?error}: after a failed sign-in); never signs in again by itself. */
    @GetMapping(SsoUiLogin.SIGNED_OUT)
    public String signedOut(HttpServletRequest request, Model model) {
        // ?error carries no value: only its presence matters
        model.addAttribute("error", request.getParameterMap().containsKey("error"));
        return "signed-out";
    }
}
