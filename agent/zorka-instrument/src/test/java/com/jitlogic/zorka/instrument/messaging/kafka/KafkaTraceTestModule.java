package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;

/**
 * Test Module {@code test/kafka-trace}: {@code KafkaScenarios.inTrace} begins a trace of type {@code http}, so the
 * consumer calls it makes run inside a trace. The Span of the trace has a context, as that of a request.
 */
public class KafkaTraceTestModule extends AgentModule {

    public static final String ID = "test/kafka-trace";

    public KafkaTraceTestModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        spy.add(spy.instrument("TEST_KAFKA_TRACE")
            .include(spy.byMethod("com.example.kafkaapp.KafkaScenarios", "inTrace"))
            .onEnter(ctx.tracer().begin("http"), ctx.tracer().injectContext(Tracer.DFK_CLIENT, null, null)));
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(ModuleCatalog.entry(ID, KafkaTraceTestModule.class.getName(),
            ctx -> new KafkaTraceTestModule(ctx)));
    }
}
