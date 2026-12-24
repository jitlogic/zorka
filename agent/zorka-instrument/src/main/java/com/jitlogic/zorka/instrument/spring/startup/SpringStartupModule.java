/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.startup;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Collections;
import java.util.Map;

/**
 * The startup of a Spring Boot application (Module {@code spring/startup}, Optional Probe Group
 * {@code spring.startup}; Boot 3.0–4.2): each {@code SpringApplication.run}, but one abandoned on purpose, is one
 * {@code startup} Span, kept whatever it takes, with the Call Tree of the startup. A run started by another on the same
 * thread (Spring Cloud's bootstrap context) is a Method Call inside it.
 */
public class SpringStartupModule extends AgentModule {

    private static final String GROUP = "spring.startup";
    private static final String APPLICATION = "org.springframework.boot.SpringApplication";
    /**
     * Thrown to abandon a run on purpose ({@code SpringApplication.from}, AOT processing): not a failure. Such a run
     * gives no Span, as the tracer marks every Span that ended with an exception as an error.
     */
    private static final String ABANDONED = APPLICATION + "$AbandonedRunException";

    private static final String APP = "APP";
    private static final String CTX = "CTX";
    private static final String ERR = "ERR";
    private static final String ERR_CLASS = "ERR_CLASS";

    private final Tracer tracer;
    private final Dyn dyn;

    public SpringStartupModule(ModuleContext ctx) {
        super(ctx);
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        ProbeGroup group = ctx.optionalGroup(GROUP);
        if (ctx.require(TracerModule.class).traceEnabled()) {
            Spy spy = ctx.spy();
            group.add(spy.instrument("SPRING_STARTUP").guard(GROUP)
                .onEnter(spy.fetchArg(APP, 0), tracer.begin(TraceTypes.STARTUP, 0),
                    tracer.formatAttrs(ctx.agentAttrs()))
                .onReturn(spy.fetchRetVal(CTX), returned())
                .onError(spy.fetchError(ERR), failed(), spy.format(ERR_CLASS, "${ERR.class.name}"),
                    tracer.filterBy(ERR_CLASS, null, null, Collections.singleton(ABANDONED), null))
                .include(spy.byMethod(0, APPLICATION, "run",
                    "org.springframework.context.ConfigurableApplicationContext", "String[]", Spy.SM_NOARGS)));
        }
    }

    private SpyProcessor returned() {
        return rec -> {
            serviceName(rec, dyn.call(dyn.get(rec.get(CTX), "environment"), "getProperty",
                "spring.application.name"));
            return rec;
        };
    }

    private SpyProcessor failed() {
        return rec -> {
            Object error = rec.get(ERR);
            // not for an abandoned run: SUBMIT_TRACE would override the drop
            if (error != null && !ABANDONED.equals(error.getClass().getName())) {
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            }
            serviceName(rec, null);
            return rec;
        };
    }

    /** Names the service after {@code applicationName}, else after the main class. */
    private void serviceName(Map<String, Object> rec, Object applicationName) {
        try {
            String name = null;
            if (applicationName instanceof String && !((String) applicationName).trim().isEmpty()) {
                name = (String) applicationName;
            } else {
                Object main = dyn.get(rec.get(APP), "mainApplicationClass");
                if (main instanceof Class) {
                    name = ((Class<?>) main).getSimpleName();
                }
            }
            if (name != null && !name.isEmpty()) {
                tracer.newAttr("service.name", name);
            }
        } catch (RuntimeException | LinkageError e) {
            // the attribute left unset; the Span and the application are not affected
        }
    }
}
