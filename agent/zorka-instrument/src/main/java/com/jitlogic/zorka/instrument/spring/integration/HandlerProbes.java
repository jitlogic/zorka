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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;

/**
 * Probe {@code SI_HANDLER}: {@code AbstractMessageHandler.handleMessage}, which no handler overrides. Every handler is a
 * Span (a handler called on the same thread by another one is its child) and a call of
 * {@code integration.handler.duration}. The Span stays the current one while {@code handleMessageInternal} runs.
 */
final class HandlerProbes {

    private final Spy spy;
    private final SiObjects objects;

    HandlerProbes(Spy spy, SiObjects objects) {
        this.spy = spy;
        this.objects = objects;
    }

    void register(ProbeGroup group) {
        CallMetric duration = group.metrics().call("integration.handler.duration", "s", "integration.handler",
            SiObjects.ENDPOINT);
        group.add(spy.instrument("SI_HANDLER")
            .include(spy.byMethod(0, "org.springframework.integration.handler.AbstractMessageHandler",
                "handleMessage", null, "org.springframework.messaging.Message", Spy.SM_NOARGS))
            .onEnter(SiObjects.args(spy.fetchArg(SiObjects.THIS, 0), objects.component(),
                objects.begin(Tracer.DFK_COMPONENT)))
            .onError(SiObjects.args(spy.fetchError(SiObjects.ERROR), objects.errorType(), objects.failed()))
            .onSubmit(spy.callStats(duration, "T", SiObjects.ENDPOINT)));
    }
}
