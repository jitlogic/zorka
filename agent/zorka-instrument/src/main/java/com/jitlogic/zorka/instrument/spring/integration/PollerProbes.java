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
package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Collections;

/**
 * Probe {@code SI_POLL}: {@code AbstractPollingEndpoint.pollForMessage}, one receive attempt of a poller with the
 * handling of its message. A poll that finds nothing is counted and its Span dropped; one that fails keeps its Span and
 * is not counted.
 */
final class PollerProbes {

    private static final String RESULT = "integration.poll.result";
    private static final String EMPTY = "empty";
    private static final String MESSAGES = "messages";
    private static final String MESSAGE = "RET";

    private final Spy spy;
    private final Tracer tracer;
    private final SiObjects objects;

    PollerProbes(ModuleContext ctx, SiObjects objects) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.objects = objects;
    }

    void register(ProbeGroup group) {
        CounterMetric polls = group.metrics().counter("integration.poll.count", "{poll}", "integration.poll",
            SiObjects.ENDPOINT, RESULT);
        SpyProcessor dropEmpty = objects.trace() ? tracer.filterBy(RESULT, null, null,
            Collections.singleton(EMPTY), Collections.singleton(MESSAGES)) : null;
        group.add(spy.instrument("SI_POLL")
            .include(spy.byMethod(0, "org.springframework.integration.endpoint.AbstractPollingEndpoint",
                "pollForMessage", null, Spy.SM_NOARGS))
            .onEnter(SiObjects.args(spy.fetchArg(SiObjects.THIS, 0), objects.component(),
                objects.begin(Tracer.DFK_COMPONENT)))
            .onReturn(SiObjects.args(spy.fetchRetVal(MESSAGE), result(), dropEmpty,
                spy.count(polls, SiObjects.ENDPOINT, RESULT)))
            .onError(SiObjects.args(spy.fetchError(SiObjects.ERROR), objects.errorType(), objects.failed())));
    }

    private static SpyProcessor result() {
        return rec -> {
            rec.put(RESULT, rec.get(MESSAGE) == null ? EMPTY : MESSAGES);
            return rec;
        };
    }
}
