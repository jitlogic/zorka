package org.springframework.web.servlet;

import com.example.http.mvc.MvcChain;
import com.example.http.mvc.Scenario;

/**
 * Test stub under Spring's name ({@code SPRING_MVC_*} hook {@code getHandler}, {@code processHandlerException} and
 * {@code render} by name only). Each protected method exists for the javax and the jakarta request and response types,
 * as the real class has one set per Framework generation; the public {@code dispatch} calls them in
 * {@code doDispatch} order. What they do is given by the {@link Scenario}.
 */
public class DispatcherServlet {

    private final Scenario scenario;

    public DispatcherServlet(Scenario scenario) {
        this.scenario = scenario;
    }

    public void dispatch(javax.servlet.http.HttpServletRequest req, javax.servlet.http.HttpServletResponse res)
        throws Exception {
        Object chain = scenario.seenChain = getHandler(req);
        scenario.seenView = null;
        if (chain == null) {
            res.setStatus(404);
            return;
        }
        Object mv = scenario.view;
        try {
            if (scenario.failure != null) {
                throw scenario.failure;
            }
        } catch (Exception ex) {
            mv = processHandlerException(req, res, ((MvcChain) chain).getHandler(), ex);
        }
        scenario.seenView = mv;
        if (mv != null) {
            render(mv, req, res);
        }
    }

    public void dispatch(jakarta.servlet.http.HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res)
        throws Exception {
        Object chain = scenario.seenChain = getHandler(req);
        scenario.seenView = null;
        if (chain == null) {
            res.setStatus(404);
            return;
        }
        Object mv = scenario.view;
        try {
            if (scenario.failure != null) {
                throw scenario.failure;
            }
        } catch (Exception ex) {
            mv = processHandlerException(req, res, ((MvcChain) chain).getHandler(), ex);
        }
        scenario.seenView = mv;
        if (mv != null) {
            render(mv, req, res);
        }
    }

    protected Object getHandler(javax.servlet.http.HttpServletRequest req) {
        return scenario.chain;
    }

    protected Object getHandler(jakarta.servlet.http.HttpServletRequest req) {
        return scenario.chain;
    }

    protected Object processHandlerException(javax.servlet.http.HttpServletRequest req,
                                             javax.servlet.http.HttpServletResponse res, Object handler,
                                             Exception ex) throws Exception {
        if (scenario.unresolved) {
            throw ex;
        }
        res.setStatus(scenario.resolvedStatus);
        return scenario.view;
    }

    protected Object processHandlerException(jakarta.servlet.http.HttpServletRequest req,
                                             jakarta.servlet.http.HttpServletResponse res, Object handler,
                                             Exception ex) throws Exception {
        if (scenario.unresolved) {
            throw ex;
        }
        res.setStatus(scenario.resolvedStatus);
        return scenario.view;
    }

    protected void render(Object mv, javax.servlet.http.HttpServletRequest req,
                          javax.servlet.http.HttpServletResponse res) throws Exception {
        rendering();
    }

    protected void render(Object mv, jakarta.servlet.http.HttpServletRequest req,
                          jakarta.servlet.http.HttpServletResponse res) throws Exception {
        rendering();
    }

    private void rendering() throws Exception {
        if (scenario.renderMillis > 0) {
            Thread.sleep(scenario.renderMillis);
        }
        if (scenario.renderFailure != null) {
            throw scenario.renderFailure;
        }
    }
}
