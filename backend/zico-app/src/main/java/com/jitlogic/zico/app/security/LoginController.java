package com.jitlogic.zico.app.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.web.csrf.CsrfToken;

/** Local Mode login page; form processing and logout are Spring Security's ({@link LocalUiLogin}). */
@Controller
@ConditionalOnSecurityMode(SecurityMode.LOCAL)
public class LoginController {

    @GetMapping(LocalUiLogin.LOGIN)
    public String login(HttpServletRequest request, CsrfToken csrf, Model model) {
        // ?error and ?logout carry no value: only their presence matters
        model.addAttribute("csrf", csrf);
        model.addAttribute("error", request.getParameterMap().containsKey("error"));
        model.addAttribute("logout", request.getParameterMap().containsKey("logout"));
        return "login";
    }
}
