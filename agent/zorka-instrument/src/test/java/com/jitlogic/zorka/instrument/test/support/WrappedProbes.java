package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Registers a Probe of a started fixture again with its processors replaced, for tests that make the processors of a
 * Module fail while transformed fakes run. Call it before the hooked classes are loaded.
 */
public final class WrappedProbes {

    private WrappedProbes() {
    }

    /**
     * @param name spy definition, registered in the fixture
     * @param wrap gives the replacement of each processor; called in the order ENTER, RETURN, ERROR, SUBMIT
     */
    public static void replace(InstrumentFixture f, String name, UnaryOperator<SpyProcessor> wrap) {
        SpyLib spy = f.agent().getSpyLib();
        SpyDefinition sdef = f.sdefs().get(name);
        SpyDefinition wrapped = spy.instance(name)
            .onEnter(wrapped(sdef, SpyLib.ON_ENTER, wrap))
            .onReturn(wrapped(sdef, SpyLib.ON_RETURN, wrap))
            .onError(wrapped(sdef, SpyLib.ON_ERROR, wrap))
            .onSubmit(wrapped(sdef, SpyLib.ON_SUBMIT, wrap))
            .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0]));
        spy.add(sdef.getGuard() != null ? wrapped.guard(sdef.getGuard()) : wrapped);
    }

    private static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, UnaryOperator<SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }
}
