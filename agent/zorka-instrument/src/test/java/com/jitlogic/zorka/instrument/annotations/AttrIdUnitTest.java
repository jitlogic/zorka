package com.jitlogic.zorka.instrument.annotations;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Tracer;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Names of attributes are looked up while a class is loaded, not when its methods are called: only the cost shows it. */
public class AttrIdUnitTest extends AnnotationsTestBase {

    /** Methods of the {@link Tracer} that were called, in order. */
    private final List<String> used = Collections.synchronizedList(new ArrayList<String>());

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(AttrIdUnitTest.class.getClassLoader(), new Class<?>[]{type},
            (proxy, method, args) -> {
                try {
                    return handler.invoke(proxy, method, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }));
    }

    /** The agent without the Module; its planner is registered here, with a Tracer that notes its calls. */
    private void startNoting() {
        start("annotations.instrument", "no");
        ModuleContext ctx = f.slots().get(f.slots().size() - 1).context();
        Tracer noting = proxy(Tracer.class, (proxy, method, args) -> {
            used.add(method.getName());
            return method.invoke(ctx.tracer(), args);
        });
        ModuleContext own = proxy(ModuleContext.class, (proxy, method, args) ->
            method.getName().equals("tracer") ? noting : method.invoke(ctx, args));
        f.agent().getSpyLib().onAnnotations(Members.PACKAGE,
            new MethodPlanner(own, ctx.metrics(), true, false, Collections.<Pattern>emptyList()));
    }

    @Test
    public void namesAreLookedUpWhenTheClassIsLoaded() throws Exception {
        startNoting();
        call();
        assertTrue(used.toString(), used.contains("attrId"));
        assertFalse(used.toString(), used.contains("newAttr"));

        used.clear();
        call();
        assertTrue(used.toString(), used.contains("newAttrById"));
        assertFalse(used.toString(), used.contains("attrId"));
        assertFalse(used.toString(), used.contains("newAttr"));

        Map<String, Object> place = attrs(spans("app").get(2));
        assertEquals("place-order", place.get("app.operation"));
        assertEquals("o1", place.get("order.id"));
        assertEquals("NEW", place.get("order.status"));
        assertEquals("rejected", attrs(spans("app").get(3)).get("error.type"));
    }

    private void call() {
        traced("Traces", "place", new Order("o1", "NEW"));
        traced("Failures", "typed", "REJECTED");
    }
}
