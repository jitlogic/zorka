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
        UnaryOperator<List<SpyProcessor>> each = processors -> {
            processors.replaceAll(wrap);
            return processors;
        };
        replace(f, name, each, each);
    }

    /**
     * As {@link #replace(InstrumentFixture, String, UnaryOperator)}, on the processors of a stage as a whole.
     *
     * @param entry gives the processors of ENTER from those of the stage, in a list it may change
     * @param exit  the same for RETURN, ERROR and SUBMIT
     */
    public static void replace(InstrumentFixture f, String name, UnaryOperator<List<SpyProcessor>> entry,
                               UnaryOperator<List<SpyProcessor>> exit) {
        SpyLib spy = f.agent().getSpyLib();
        SpyDefinition sdef = f.sdefs().get(name);
        SpyDefinition wrapped = spy.instance(name)
            .onEnter(args(sdef, SpyLib.ON_ENTER, entry))
            .onReturn(args(sdef, SpyLib.ON_RETURN, exit))
            .onError(args(sdef, SpyLib.ON_ERROR, exit))
            .onSubmit(args(sdef, SpyLib.ON_SUBMIT, exit))
            .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0]));
        spy.add(sdef.getGuard() != null ? wrapped.guard(sdef.getGuard()) : wrapped);
    }

    /**
     * As {@link #replace(InstrumentFixture, String, UnaryOperator)}, with one replacement for the processors of ENTER
     * and one for those of the other stages; the rest of the definition is kept, the Module's fault accounting too.
     *
     * @param name  spy definition, registered in the fixture
     * @param entry gives the replacement of each ENTER processor
     * @param exit  gives the replacement of each processor of the other stages
     */
    public static void replaceByStage(InstrumentFixture f, String name, UnaryOperator<SpyProcessor> entry,
                                      UnaryOperator<SpyProcessor> exit) {
        SpyDefinition sdef = f.sdefs().get(name);
        f.agent().getSpyLib().add(sdef.mapProcessors(
            p -> sdef.getProcessors(SpyLib.ON_ENTER).contains(p) ? entry.apply(p) : exit.apply(p)));
    }

    private static SpyDefArg[] args(SpyDefinition sdef, int stage, UnaryOperator<List<SpyProcessor>> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        args.addAll(wrap.apply(new ArrayList<SpyProcessor>(sdef.getProcessors(stage))));
        return args.toArray(new SpyDefArg[0]);
    }
}
