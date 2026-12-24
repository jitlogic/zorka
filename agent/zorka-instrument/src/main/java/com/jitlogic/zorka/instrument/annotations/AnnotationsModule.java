package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Spans, attributes and metrics for the methods that an application marks with the annotations of
 * {@code zorka-annotations} (Module {@code annotations}, Probe Group {@code annotations}). Behaviour: the annotation
 * reference manual. The Module is created by {@code init}; a Module Trigger can't do it, as annotation classes are
 * never loaded.
 */
public class AnnotationsModule extends AgentModule {

    public AnnotationsModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group("annotations");
        if (!group.enabled()) {
            return;
        }
        // required also with the tracer off: it is what tells core not to trace instrumented methods then
        TracerModule tracer = ctx.require(TracerModule.class);
        ctx.spy().onAnnotations(Members.PACKAGE, new MethodPlanner(ctx, group.metrics(),
            tracer.traceEnabled(), tracer.dtraceEnabled(), excluded(ctx)));
    }

    /** The class patterns of {@code annotations.exclude}, read as those of spy matchers. */
    private static List<Pattern> excluded(ModuleContext ctx) {
        List<Pattern> ret = new ArrayList<Pattern>();
        for (String s : ctx.config().list("annotations.exclude")) {
            try {
                ret.add(Pattern.compile(s.startsWith("~") ? s.substring(1) : s.replace(".", "\\.").replace("$", "\\$")
                    .replace("**", ".+").replace("*", "[a-zA-Z0-9_]+")));
            } catch (PatternSyntaxException e) {
                ctx.log().warn("annotations.exclude: pattern '{}' is ignored: {}", s, e.getDescription());
            }
        }
        return ret;
    }
}
