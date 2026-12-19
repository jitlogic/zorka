package com.jitlogic.zorka.common.stats;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Numbering of the {@link AgentDiagnostics} counters: one constant per counter, dense from 0, one name each. */
public class AgentDiagnosticsUnitTest {

    private static List<Field> counterConstants() {
        List<Field> ret = new ArrayList<Field>();
        for (Field f : AgentDiagnostics.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isPublic(m) && Modifier.isStatic(m) && Modifier.isFinal(m) && f.getType() == int.class) {
                ret.add(f);
            }
        }
        return ret;
    }

    @Test
    public void constantsAreUniqueAndDenseFromZero() throws Exception {
        List<Field> constants = counterConstants();
        Set<Integer> values = new TreeSet<Integer>();
        for (Field f : constants) {
            int v = f.getInt(null);
            assertTrue(f.getName() + " = " + v + " is taken twice", values.add(v));
            assertTrue(f.getName() + " = " + v + " is out of range", v >= 0 && v < AgentDiagnostics.numCounters());
        }
        assertEquals(AgentDiagnostics.numCounters(), constants.size());
    }

    @Test
    public void everyCounterHasAName() {
        Set<String> names = new TreeSet<String>();
        for (int i = 0; i < AgentDiagnostics.numCounters(); i++) {
            String name = AgentDiagnostics.getName(i);
            assertTrue("counter " + i, name != null && !name.isEmpty());
            assertTrue("name " + name + " is taken twice", names.add(name));
        }
    }
}
