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

package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Elasticsearch clients (Module {@code db/elasticsearch}, Probe Group {@code elasticsearch}): elasticsearch-java over
 * the low-level {@code elasticsearch-rest-client} and {@code elasticsearch-rest5-client}, those clients used alone, and
 * the operation of Spring Data Elasticsearch's template. One {@code db} Span per request, which stands for the HTTP
 * request: the Apache client beneath makes no {@code http} Span. The metric is the shared
 * {@code db.client.operation.duration}. See {@link ElasticsearchProbes}.
 *
 * <p>The messages of the exceptions of both clients, and of their wrappers, are not recorded: they hold paths with
 * document ids, response bodies and search text.</p>
 *
 * <p>With {@code tracer = no} no Probe is registered: the duration of an async call comes from its Async Span.</p>
 */
public class ElasticsearchModule extends AgentModule {

    /** Probe Group of the Elasticsearch Probes, and their re-entry guard. */
    public static final String GROUP = "elasticsearch";

    private ElasticsearchProbes probes;

    public ElasticsearchModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        HttpModule http = ctx.require(HttpModule.class);
        ProbeGroup group = ctx.group(GROUP);
        DbMetrics.Operations metric = DbMetrics.operations(group.metrics());
        if (!tm.traceEnabled()) {
            ctx.log().info("Elasticsearch Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        probes = new ElasticsearchProbes(ctx, http, metric, tm.dtraceEnabled(), tm.minTraceTime());
        probes.register(group);
        if (group.enabled()) {
            tm.hideMessagesIf(EsCall::isClientException);
        }
    }

    /** @return the Probes; null without the tracer */
    ElasticsearchProbes probes() {
        return probes;
    }
}
