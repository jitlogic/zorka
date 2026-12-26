package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** How naming an {@code @Async} call reads its interceptor: it runs on every call. */
public class AsyncHotPathUnitTest extends AsyncTestBase {

    /** The {@code executors} field is read through a view ({@code Dyn.fieldView}), not by name through {@code Dyn.get}. */
    @Test
    public void theExecutorsOfAnInterceptorAreReadThroughAView() throws Exception {
        // the Module is not loaded: its Probes are registered here, with a Dyn that records the paths it is asked for
        startWith(new String[] {"zabbix"});
        final ModuleContext real = f.slots().get(0).context();
        final List<String> paths = new CopyOnWriteArrayList<String>();
        final Dyn dyn = proxy(Dyn.class, real.dyn(), (method, args) -> {
            if ("get".equals(method.getName())) {
                paths.addAll(Arrays.asList((String[]) args[1]));
            }
        });
        ModuleContext ctx = (ModuleContext) Proxy.newProxyInstance(ModuleContext.class.getClassLoader(),
            new Class<?>[] {ModuleContext.class},
            (p, method, args) -> "dyn".equals(method.getName()) ? dyn : invoke(real, method, args));
        AsyncProbes probes = new AsyncProbes(ctx);
        SpyLib spy = f.agent().getSpyLib();
        spy.add(
            spy.instance("SUBMIT").onEnter(spy.fetchArg(AsyncProbes.INVOCATION, 1),
                f.agent().getTracerLib().handOff(AsyncProbes.INVOCATION))
                .include(spy.byMethod(AsyncProbes.INTERCEPTOR, "invoke")),
            spy.instance("RUN")
                .onEnter(spy.fetchArg(AsyncProbes.THIS, 0), spy.fetchArg(AsyncProbes.INVOCATION, 1),
                    spy.fetchArg(AsyncProbes.METHOD, 2), probes.enter())
                .onReturn(probes.exit()).onError(probes.exit())
                .include(spy.byMethod(0, AsyncProbes.INTERCEPTOR, "lambda$invoke$*", null,
                    AsyncProbes.INVOCATION_TYPE, AsyncProbes.METHOD_TYPE, Spy.SM_NOARGS)));
        Object interceptor = interceptor(pool, "work-", "workPool");

        final Future<?>[] result = new Future<?>[1];
        traced(() -> result[0] = async(interceptor, "work", () -> "result"));
        assertEquals("result", result[0].get(10, TimeUnit.SECONDS));
        awaitWorker();

        assertEquals("workPool", attr(onlySpan(TraceTypes.ASYNC), "executor.name"));
        assertFalse(paths.toString(), paths.contains("executors") || paths.contains(".executors"));
    }

    private interface Watcher {
        void on(Method method, Object[] args);
    }

    private static <T> T proxy(Class<T> iface, T target, Watcher watcher) {
        InvocationHandler h = (p, method, args) -> {
            watcher.on(method, args);
            return invoke(target, method, args);
        };
        return iface.cast(Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, h));
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
