package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Four spy definitions, for the self-test of the fault-injection kit: one with a processor that fails on a null and
 * on a hostile value, one that reads its field safely, one that calls a getter named in its chain, one that
 * attaches the error it was given as the cause of its own exception.
 */
public class FaultyTestModule extends AgentModule {

    public FaultyTestModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        final Dyn dyn = ctx.dyn();

        SpyProcessor faultyToString = rec -> {
            rec.get("A").toString();
            return rec;
        };
        SpyProcessor safeDyn = rec -> {
            Object v = rec.get("A");
            if (v != null) {
                dyn.call(v, "name");
            }
            return rec;
        };
        SpyProcessor getter = rec -> {
            Object v = rec.get("A");
            if (v == null) {
                return rec;
            }
            Method m;
            try {
                m = v.getClass().getMethod("getFaultyName");
            } catch (NoSuchMethodException e) {
                return rec;
            }
            try {
                m.invoke(v);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof RuntimeException) {
                    throw (RuntimeException) e.getCause();
                }
                throw new IllegalStateException(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            return rec;
        };

        SpyProcessor rethrower = rec -> {
            Object err = rec.get("E");
            IllegalStateException ex = new IllegalStateException("rethrown");
            if (err instanceof Throwable) {
                ex.initCause((Throwable) err);
            }
            throw ex;
        };

        spy.add(spy.instrument("TEST_FAULTY_TOSTRING")
            .onEnter(spy.fetchArg("A", 0), faultyToString)
            .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "toStringing")));
        spy.add(spy.instrument("TEST_SAFE_DYN")
            .onEnter(spy.fetchArg("A", 0), safeDyn)
            .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "dyning")));
        spy.add(spy.instrument("TEST_FAULTY_GETTER")
            .onEnter(spy.fetchArg("A", 0), spy.put("NAME", "faultyName"), getter)
            .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "getting")));
        spy.add(spy.instrument("TEST_FAULTY_RETHROW")
            .onError(spy.fetchError("E"), rethrower)
            .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "rethrowing")));
        ctx.tracer().exclude("com.example.fakeapp.**");
    }
}
