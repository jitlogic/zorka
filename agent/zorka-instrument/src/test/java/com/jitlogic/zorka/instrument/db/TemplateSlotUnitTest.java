/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class TemplateSlotUnitTest {

    private final TemplateSlot slot = new TemplateSlot();

    private static Map<String, Object> record(Object method) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("method", method);
        return rec;
    }

    @Test
    public void enterTakesTheOperationOfItsFieldAndLeaveEmptiesTheSlot() {
        Map<String, Object> rec = record("findById");

        assertSame(rec, slot.enter("method").process(rec));
        assertEquals("findById", slot.get());

        assertSame(rec, slot.leave().process(rec));
        assertNull(slot.get());
    }

    @Test
    public void aMissingOrForeignFieldAndANullOperationLeaveTheSlotAsItWas() {
        slot.set("find");

        Map<String, Object> missing = new HashMap<String, Object>();
        assertSame(missing, slot.enter("method").process(missing));
        slot.enter("method").process(record(42));
        slot.set(null);

        assertEquals("find", slot.get());
    }

    @Test
    public void anotherThreadSeesNothing() throws Exception {
        slot.set("find");

        AtomicReference<String> seen = new AtomicReference<String>("not run");
        Thread thread = new Thread(() -> seen.set(slot.get()));
        thread.start();
        thread.join();

        assertNull(seen.get());
    }

    @Test
    public void twoSlotsDoNotSeeEachOther() {
        TemplateSlot other = new TemplateSlot();
        slot.set("find");
        assertNull(other.get());

        other.set("insert");
        other.leave().process(record(null));
        assertEquals("find", slot.get());
    }
}
