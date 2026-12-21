package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Spring 5 (Module {@code libs/spring5}): no Probe of its own any more, kept for its obsolete keys and because
 * {@code libs/spring} requires it. Spring MVC route, handler, resolved exception and view render are the Module
 * {@code http/spring-mvc}; client requests are the Module {@code http/spring-client}; messaging over RabbitMQ is a
 * Module and Probe Group of its own.
 */
public class Spring5Module extends AgentModule {

    /** Hint of the keys that only the RabbitMQ Probes, now a Probe Group of their own, read. */
    private static final String MOVED = "RabbitMQ has a Probe Group of its own: switch it with its instrument key "
        + "(see the RabbitMQ page of the Probe docs)";

    public Spring5Module(ModuleContext ctx) {
        super(ctx);
        ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        cfg.obsolete("spring.stats.mbean", "Spring statistics are the metrics http.client.request.duration and the "
            + "messaging metrics");
        cfg.obsolete("spring.trace.time", "no Probe of libs/spring5 reads it any more");
        cfg.obsolete("spring.instrument.all", "use http.server.instrument");
        cfg.obsolete("spring.instrument.invocable.handler", "use http.server.instrument");
        cfg.obsolete("spring.trace", MOVED);
        cfg.obsolete("spring.stats", MOVED);
    }
}
