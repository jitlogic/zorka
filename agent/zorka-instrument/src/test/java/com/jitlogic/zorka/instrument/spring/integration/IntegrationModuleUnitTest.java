package com.jitlogic.zorka.instrument.spring.integration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Module {@code spring/integration}: its switch, and what is left with the tracer off. */
public class IntegrationModuleUnitTest extends SiTestBase {

    @Test
    public void theGroupCanBeSwitchedOff() {
        start("integration.instrument", "no");
        handle("orders", NOTHING);

        assertEquals(0, spans().size());
        assertFalse(f.sdefs().toString(), f.sdefs().toString().contains("SI_"));
    }

    @Test
    public void withTheTracerOffHandlersAreCounted() {
        start("tracer", "no");
        handle("orders", NOTHING);
        RuntimeException e = new IllegalStateException();
        assertThrows(e, () -> handle("orders", () -> {
            throw e;
        }));

        assertEquals(0, spans().size());
        assertEquals(2, metric("integration.handler.calls[orders]"));
        assertEquals(1, metric("integration.handler.errors[orders]"));
    }
}
