package com.jitlogic.zorka.instrument.spring.resilience;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ResilienceNamesUnitTest {

    @Test
    public void theNameStartsAtTheFirstSegmentThatIsNotAPackage() {
        assertEquals("RetryTarget.call", ResilienceNames.simple("com.example.RetryTarget.call"));
        assertEquals("Outer$Inner.run", ResilienceNames.simple("com.example.Outer$Inner.run"));
    }

    @Test
    public void everythingFromTheFirstSlashGoes() {
        assertEquals("Foo$$Lambda", ResilienceNames.simple("com.example.Foo$$Lambda/0x01"));
        assertEquals("Foo$$Lambda", ResilienceNames.simple("com.example.Foo$$Lambda/0x000072a1.2b"));
    }

    @Test
    public void aNameWithoutSuchASegmentStaysAsItIs() {
        assertEquals("my-op", ResilienceNames.simple("my-op"));
        assertEquals("orders.load.all", ResilienceNames.simple("orders.load.all"));
        assertEquals("orders.load", ResilienceNames.simple("orders.load/1"));
        assertEquals("", ResilienceNames.simple(""));
        assertEquals("a..b.", ResilienceNames.simple("a..b."));
        assertNull(ResilienceNames.simple(null));
    }
}
