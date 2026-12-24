package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** The group switches of {@code db/hazelcast} and {@code db/infinispan}, and the tracer they need. */
public class MapCallsSwitchUnitTest {

    private static List<String> probes(String module, boolean tracer, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(module).tracer(tracer);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        List<String> ret = new ArrayList<String>();
        try (InstrumentFixture f = b.start()) {
            assertEquals(0, f.configErrors());
            for (String name : f.sdefs().keySet()) {
                if (name.startsWith("HZ_") || name.startsWith("ISPN_")) {
                    ret.add(name);
                }
            }
        }
        return ret;
    }

    @Test
    public void bothGroupsAreOnByDefault() {
        assertEquals("[HZ_ASYNC, HZ_DONE, HZ_INVOKE, HZ_OP]", probes("db/hazelcast", true).toString());
        assertEquals("[ISPN_ASYNC, ISPN_BEGIN_14, ISPN_BEGIN_15, ISPN_DONE_14, ISPN_DONE_15, ISPN_OP]",
            probes("db/infinispan", true).toString());
    }

    @Test
    public void aSwitchedOffGroupRegistersNoProbe() {
        assertEquals("[]", probes("db/hazelcast", true, "hazelcast.instrument", "no").toString());
        assertEquals("[]", probes("db/infinispan", true, "infinispan.instrument", "no").toString());
    }

    @Test
    public void withoutTheTracerNoProbeIsRegistered() {
        assertEquals("[]", probes("db/hazelcast", false).toString());
        assertEquals("[]", probes("db/infinispan", false).toString());
    }
}
