package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.AnnotationHandler;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.MetricsModule;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the annotations of a method into one spy definition while its class is loaded: everything that can be done
 * once is done here and in {@link MethodPlan}, so that {@link MethodProbe} has little left for each call. Never throws:
 * core would leave out the whole class. Thread-safe.
 */
final class MethodPlanner implements AnnotationHandler {

    final Spy spy;
    final Tracer tracer;
    final Dyn dyn;
    final Warnings warnings;
    final SharedMetrics metrics;

    /** Labels that the agent adds to samples itself, as Prometheus writes them; {@code le} only to those of {@code @Timed}. */
    final Set<String> reservedLabels = new HashSet<String>(Arrays.asList("error_type", "__name__"));

    /** True when the tracer is on. */
    final boolean tracing;

    /** Longest text of an attribute or label. */
    final int textMax;

    final MethodProbe.SpanIds spanIds;

    /**
     * What each Span of {@code @Trace} gets besides its own attributes: those of the agent and, with distributed
     * tracing, a context, which makes it a child of the Span around it.
     */
    final SpyProcessor[] spanCommon;

    private final List<Pattern> excluded;

    /**
     * @param metrics  where the metrics are declared
     * @param tracing  true when the tracer is on
     * @param dtrace   true when distributed tracing is on too
     * @param excluded patterns of class names whose annotations are ignored
     */
    MethodPlanner(ModuleContext ctx, Metrics metrics, boolean tracing, boolean dtrace, List<Pattern> excluded) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.warnings = new Warnings(ctx.log());
        this.metrics = new SharedMetrics(ctx, metrics, ctx.config().intValue("annotations.label.values.max", 50));
        for (String attribute : ctx.agentAttrs().keySet()) {
            reservedLabels.add(MetricsModule.prometheusLabel(attribute));
        }
        this.tracing = tracing;
        this.textMax = Math.max(0, ctx.config().intValue("annotations.text.max", 1024));
        this.spanIds = new MethodProbe.SpanIds(tracer);
        SpyProcessor agent = tracer.formatAttrs(ctx.agentAttrs());
        this.spanCommon = dtrace
            ? new SpyProcessor[]{agent, tracer.injectContext(Tracer.DFK_COMPONENT, null, null)}
            : new SpyProcessor[]{agent};
        this.excluded = excluded;
    }

    @Override
    public List<SpyDefinition> instrument(AnnotatedMethod method) {
        try {
            for (Pattern p : excluded) {
                if (p.matcher(method.className()).matches()) {
                    return Collections.emptyList();
                }
            }
            SpyDefinition sdef = new MethodPlan(this, method).definition();
            return sdef != null ? Collections.singletonList(sdef) : Collections.<SpyDefinition>emptyList();
        } catch (Throwable e) {
            warnings.skipped("(all)", method.className() + "." + method.methodName() + method.descriptor(), e.toString());
            return Collections.emptyList();
        }
    }
}
