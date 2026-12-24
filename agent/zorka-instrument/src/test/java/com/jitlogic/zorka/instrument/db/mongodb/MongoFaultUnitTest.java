package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.mongodb.internal.connection.CommandMessage513;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Driver objects that fail or have unexpected types, and processors that throw or drop their record: the application
 * sees nothing of it.
 */
public class MongoFaultUnitTest extends MongoTestBase {

    /** Stands for a connection or pool whose server id fails. */
    @SuppressWarnings("unused")
    private static final class Holder {
        private final Object serverId = new Object() {
            public Object getAddress() {
                throw new IllegalStateException("fault");
            }
        };
    }

    /** A document that has a first key but fails when a value is read. */
    private static final class FailingDocument extends BsonDocument {
        @Override
        public BsonValue get(Object key) {
            throw new IllegalStateException("fault");
        }
    }

    private static Map<String, Object> rec(Object self, Object message) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", self);
        rec.put("MSG", message);
        return rec;
    }

    @Test
    public void aCommandThatCanOnlyBeNamedIsStillASpanAndARecord() {
        BsonDocument find = new FailingDocument().append("find", "items");
        Map<String, Object> rec = rec(new Holder(), new CommandMessage513("shop", find));
        rec.put("T", 1000L);

        f.run("MONGO_CMD", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);

        TraceRecord span = onlySpan();
        assertEquals("find", attr(span, "db.operation.name"));
        assertNull(attr(span, "db.collection.name"));
        assertNull(attr(span, "server.address"));
        assertEquals(Collections.singletonMap("[mongodb, shop, find, null, null]", 1L), series());
    }

    @Test
    public void unexpectedObjectsGiveNoSpan() {
        for (Object message : new Object[] {null, "text", new CommandMessage513("shop", null)}) {
            assertNull(f.run("MONGO_CMD", rec(null, message), SpyLib.ON_ENTER));
            f.run("MONGO_CMD_ASYNC", rec("text", message), SpyLib.ON_ENTER);
            assertNull(f.run("MONGO_CMD_ASYNC_BEGIN", rec(new Object(), null), SpyLib.ON_RETURN));
        }
        f.run("MONGO_CMD_ASYNC_END", rec(null, null), SpyLib.ON_ENTER);
        f.run("MONGO_CMD_ASYNC_ERROR", rec(null, null), SpyLib.ON_ENTER);

        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());
    }

    @Test
    public void aPoolOrAnEventThatCannotBeReadIsNoFault() {
        f.run("MONGO_POOL", rec(new Holder(), null), SpyLib.ON_RETURN);
        f.run("MONGO_POOL", rec(null, null), SpyLib.ON_RETURN);
        f.run("MONGO_POOL_TIMEOUT", rec(new Holder(), null), SpyLib.ON_RETURN);
        f.run("MONGO_CHANGE_EVENT", rec("text", "text"), SpyLib.ON_ENTER);

        assertNull(attr(onlySpan(), "db.operation.name"));
        assertNull(attr(onlySpan(), "db.collection.name"));
    }

    /** What the application sees of every kind of call. */
    private String outcomes() {
        StringBuilder sb = new StringBuilder();
        String[] find = {"find", "items"};
        for (String version : new String[] {"4.8", "5.13"}) {
            sb.append(app.call(APP, "sync", version, "ok", find));
            try {
                app.call(APP, "sync", version, "command error", find);
            } catch (RuntimeException e) {
                sb.append(e);
            }
            app.call(APP, "async", version, true, new String[] {"succeeded"}, find);
            app.call(APP, "async", version, false, new String[] {"command error"}, find);
        }
        app.call(APP, "nested", true);
        app.call(APP, "failingToEncode", true);
        app.call(APP, "failingToEncodeThenSync", (Object) find);
        app.call(APP, "pooled", true);
        app.call(APP, "pooled", false);
        try {
            app.call(APP, "timeOut", app.call(APP, "pool", 3, 3, 0));
        } catch (RuntimeException e) {
            sb.append(e);
        }
        app.call(APP, "template", "findOne");
        app.call(APP, "event", true, false);
        return sb.toString();
    }

    private void unchangedWith(boolean dropping) {
        String expected = outcomes();
        final AtomicInteger faults = new AtomicInteger();
        SpyProcessor fault = rec -> {
            faults.incrementAndGet();
            if (dropping) {
                return null;
            }
            throw new IllegalStateException("injected fault");
        };
        List<SpyDefinition> faulty = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("MONGO_")) {
                faulty.add(sdef.mapProcessors(p -> fault));
            }
        }
        assertEquals("Probes", 12, faulty.size());
        f.agent().getSpyLib().add(faulty.toArray(new SpyDefinition[0]));

        assertEquals(expected, outcomes());
        assertTrue("the faulty processors ran", faults.get() > 0);
    }

    @Test
    public void callsAreUnchangedWhenProcessorsThrow() {
        unchangedWith(false);
    }

    @Test
    public void callsAreUnchangedWhenProcessorsReturnNull() {
        unchangedWith(true);
    }
}
