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
package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * Probe of reactive repositories (group {@code spring.data}): {@code SD_REACTIVE_REPOSITORY} counts every invocation
 * of a method that returns a reactive type or is a Kotlin {@code suspend} function, on the hook of
 * {@code SD_REPOSITORY}. The count is made when the method is called, however often its publisher is then subscribed
 * to. No Span, no duration and nothing of the tracer: the Probe works with tracing off.
 */
final class SpringDataReactiveProbes {

    private final Spy spy;
    private final ProbeGroup group;
    private final RepositoryKinds kinds;

    SpringDataReactiveProbes(ModuleContext ctx, ProbeGroup group, RepositoryKinds kinds) {
        this.spy = ctx.spy();
        this.group = group;
        this.kinds = kinds;
    }

    void register() {
        CounterMetric invocations = group.metrics().counter("spring.data.repository.reactive.invocations",
            "{invocation}", "spring.data.repository.reactive",
            SpringDataProbes.REPOSITORY_NAME, SpringDataProbes.REPOSITORY_METHOD);
        group.add(spy.instrument("SD_REACTIVE_REPOSITORY")
            .onEnter(spy.fetchArg(SpringDataProbes.THIS, 0), spy.fetchArg(SpringDataProbes.REPOSITORY, 1), describe(),
                spy.count(invocations, SpringDataProbes.REPOSITORY, SpringDataProbes.METHOD))
            .include(SpringDataProbes.invocation(spy)));
    }

    /** The names of a reactive call; drops the record of any other. */
    private SpyProcessor describe() {
        return rec -> {
            Object invoker = rec.get(SpringDataProbes.THIS);
            if (!kinds.reactive(invoker)) {
                return null;
            }
            rec.put(SpringDataProbes.REPOSITORY, RepositoryKinds.name(rec.get(SpringDataProbes.REPOSITORY)));
            rec.put(SpringDataProbes.METHOD, kinds.method(invoker));
            return rec;
        };
    }
}
