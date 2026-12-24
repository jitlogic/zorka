package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.ModuleLog;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The registry of binding names: identity keys, the limit of 1024 entries and its one warning. */
public class StreamBindingsUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final StreamBindings bindings = new StreamBindings(new ModuleLog() {
        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(String message, Object... args) {
        }

        @Override
        public void info(String message, Object... args) {
        }

        @Override
        public void warn(String message, Object... args) {
            warnings.add(message);
        }

        @Override
        public void error(String message, Object... args) {
            throw new AssertionError(message);
        }
    });

    @Test
    public void namesAreKeptByTheIdentityOfTheKey() {
        Object key = new ArrayList<Object>();
        Object equalKey = new ArrayList<Object>();
        assertNull(bindings.get(key));

        bindings.put(key, "in-0");

        assertEquals("in-0", bindings.get(key));
        assertNull(bindings.get(equalKey));
        assertNull(bindings.get(null));
    }

    @Test
    public void aNewBindingOfAKeyReplacesItsName() {
        Object key = new Object();
        bindings.put(key, "in-0");
        bindings.put(key, "in-1");

        assertEquals("in-1", bindings.get(key));
    }

    @Test
    public void noKeyAndNoNameAreIgnored() {
        Object key = new Object();
        bindings.put(null, "in-0");
        bindings.put(key, null);
        bindings.put(key, "");

        assertNull(bindings.get(key));
        assertEquals(0, warnings.size());
    }

    @Test
    public void the1025thKeyIsNotAddedAndTheFullRegistryWarnsOnce() {
        List<Object> keys = new ArrayList<Object>();
        for (int i = 0; i < 1024; i++) {
            keys.add(new Object());
            bindings.put(keys.get(i), "b" + i);
        }
        assertEquals("b1023", bindings.get(keys.get(1023)));
        assertEquals(0, warnings.size());

        Object refused = new Object();
        Object other = new Object();
        bindings.put(refused, "x");
        bindings.put(other, "y");
        bindings.put(keys.get(0), "again");

        assertNull(bindings.get(refused));
        assertNull(bindings.get(other));
        assertEquals("again", bindings.get(keys.get(0)));
        assertEquals(1, warnings.size());
    }
}
