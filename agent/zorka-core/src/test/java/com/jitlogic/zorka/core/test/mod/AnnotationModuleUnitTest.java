package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.test.spy.support.AnnotatedFixture;
import com.jitlogic.zorka.core.test.spy.support.ann.Mark;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code onAnnotations} of a Module: its registration ends with the Module, and its errors are the Module's. */
public class AnnotationModuleUnitTest extends ZorkaFixture {

    private static final String FIX = AnnotatedFixture.class.getName();

    /** Instruments every method of an annotated class with a failing processor. */
    public static class Annotations extends AgentModule {
        public Annotations(ModuleContext ctx) {
            super(ctx);
            Spy spy = ctx.spy();
            SpyProcessor failing = rec -> {
                throw new IllegalStateException("processor boom");
            };
            spy.onAnnotations(Mark.class.getPackage().getName(),
                    m -> Collections.singletonList(spy.instance("ann").onEnter(failing)));
        }
    }

    public static class FailingHandler extends AgentModule {
        public FailingHandler(ModuleContext ctx) {
            super(ctx);
            ctx.spy().onAnnotations(Mark.class.getPackage().getName(), m -> {
                throw new IllegalStateException("handler boom");
            });
        }
    }

    /** Its constructor fails after the registration. */
    public static class Broken extends AgentModule {
        public Broken(ModuleContext ctx) {
            super(ctx);
            ctx.spy().onAnnotations(Mark.class.getPackage().getName(),
                    m -> Collections.singletonList(ctx.spy().instance("broken")));
            throw new IllegalStateException("constructor boom");
        }
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(ModuleCatalog.of(
                ModuleCatalog.entry("annotations", Annotations.class.getName(), Annotations::new, "com.example.good."),
                ModuleCatalog.entry("failing", FailingHandler.class.getName(), FailingHandler::new, "com.example.failing."),
                ModuleCatalog.entry("broken", Broken.class.getName(), Broken::new, "com.example.broken.")));
    }

    /** Creates the Module by its trigger. */
    private void create(String trigger) {
        agentInstance.getModuleManager().probe("com.example." + trigger + ".Cls");
    }

    private ModuleFaults faults(String moduleId) {
        for (ModuleSlot s : agentInstance.getModuleManager().registry().slots()) {
            if (s.id().equals(moduleId)) {
                return s.faults();
            }
        }
        throw new AssertionError("no module " + moduleId);
    }

    private byte[] transform() throws Exception {
        return CoreTestUtil.transform(spyTransformer, FIX).transformedBytecode;
    }

    @Test
    public void stoppedModuleLeavesNothingBehind() throws Exception {
        create("good");
        assertNotNull(transform());
        Map<Integer, SpyContext> byId = CoreTestUtil.getField(spyTransformer, "ctxById");
        Map<SpyContext, SpyContext> instances = CoreTestUtil.getField(spyTransformer, "ctxInstances");
        assertFalse(byId.isEmpty());

        agentInstance.getModuleManager().registry().stop();

        assertTrue(byId.isEmpty());
        assertTrue(instances.isEmpty());
        assertNull(transform());
    }

    @Test
    public void processorErrorsCountForTheModule() throws Exception {
        create("good");
        transform();

        Object ret = CoreTestUtil.invokeStatic(spyTransformer, FIX, "staticParams", 1.5, 2L, "t");

        assertEquals("the application is not affected", "t21.5", ret);
        assertEquals(1, faults("annotations").errors());
    }

    @Test
    public void handlerErrorsCountForTheModule() throws Exception {
        create("failing");

        assertNull(transform());
        assertNull(transform());

        assertEquals(1, faults("failing").errors());
    }

    @Test
    public void moduleWhoseConstructorFailsRegistersNothing() throws Exception {
        create("broken");

        assertNull(transform());
    }
}
