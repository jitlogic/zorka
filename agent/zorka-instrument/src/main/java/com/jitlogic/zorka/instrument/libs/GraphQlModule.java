/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Spring GraphQL executions on GraphQL Java (Module {@code libs/graphql}, Probe Group {@code graphql}): every
 * execution is one {@code graphql} Async Span, child of the Span current when it starts, with
 * {@code graphql.operation.type}, {@code graphql.operation.name} and, for a result with errors,
 * {@code graphql.operation.error_count} and {@code error.type}; counted once in {@code graphql.server.request.duration}
 * when Spring GraphQL builds its response.
 *
 * <ul>
 *   <li>{@code GRAPHQL_EXECUTE}: {@code GraphQL.executeAsync(ExecutionInput)} (outermost, guard {@code graphql}): begins
 *       the Span keyed by that input and remembers it for the thread until the method exits.</li>
 *   <li>{@code GRAPHQL_OPERATION}: {@code Execution.executeOperation} (private): type and name of the selected operation
 *       on the thread's execution. GraphQL Java replaces the input inside {@code executeAsync}, so the execution is
 *       found through the thread, never through the {@code ExecutionContext}.</li>
 *   <li>{@code GRAPHQL_RESPONSE}: constructor {@code DefaultExecutionGraphQlResponse(ExecutionInput, ExecutionResult)},
 *       which Spring GraphQL calls with the very input it gave {@code executeAsync}: ends the Span and records the
 *       metric. A later construction with the same input (a transport subclass, {@code transform}) finds no open
 *       Span and does nothing.</li>
 * </ul>
 *
 * <p>Needs the tracer: with {@code tracer = no} no Probe is registered and no metric declared. The document and the
 * variables are never read; no {@code Instrumentation} is registered and no future or publisher is wrapped.</p>
 */
public class GraphQlModule extends AgentModule {

    /** Probe Group of the GraphQL Probes. */
    public static final String GROUP = "graphql";

    /** Re-entry guard: the outermost {@code executeAsync} of a thread. */
    public static final String GUARD = "graphql";

    private static final String INPUT = "graphql.ExecutionInput";
    private static final String RESULT = "graphql.ExecutionResult";
    private static final String RESPONSE = "org.springframework.graphql.support.DefaultExecutionGraphQlResponse";

    public GraphQlModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("GraphQL Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        Dyn dyn = ctx.dyn();
        GraphQlStash stash = new GraphQlStash();

        CallMetric metric = group.metrics().call("graphql.server.request.duration", "s", "graphql.server",
            GraphQlProcessors.TYPE, GraphQlProcessors.NAME);

        group.add(
            spy.instrument("GRAPHQL_EXECUTE")
                .include(spy.byMethod(0, "graphql.GraphQL", "executeAsync", null, INPUT))
                .guard(GUARD)
                .onEnter(spy.fetchArg("INPUT", 1),
                    tracer.asyncBegin(TraceTypes.GRAPHQL, "INPUT"),
                    new AgentAttrs(spy, tracer, "INPUT", ctx.agentAttrs()),
                    new GraphQlProcessors.Remember(stash))
                .onReturn(new GraphQlProcessors.Forget(stash))
                .onError(new GraphQlProcessors.Forget(stash)),

            spy.instrument("GRAPHQL_OPERATION")
                .include(spy.byMethod(0, "graphql.execution.Execution", "executeOperation", null,
                    "graphql.execution.ExecutionContext", "java.lang.Object", "graphql.language.OperationDefinition"))
                .onEnter(spy.fetchArg("OP", 3), new GraphQlProcessors.Operation(dyn, tracer, stash)),

            spy.instrument("GRAPHQL_RESPONSE")
                .include(spy.byMethod(0, RESPONSE, "<init>", "void", INPUT, RESULT))
                .onReturn(spy.fetchArg("INPUT", 1), spy.fetchArg("RESULT", 2),
                    new GraphQlProcessors.End(dyn, tracer, metric)));
    }
}
