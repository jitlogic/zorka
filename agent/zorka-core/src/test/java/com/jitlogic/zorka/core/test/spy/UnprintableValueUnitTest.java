package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.SpyStateShelf;
import com.jitlogic.zorka.core.spy.plugins.GetterProcessor;
import com.jitlogic.zorka.core.spy.plugins.SetFilterProcessor;
import com.jitlogic.zorka.core.spy.plugins.SpyStateShelfProcessor;
import com.jitlogic.zorka.core.spy.plugins.TraceAttrProcessor;
import com.jitlogic.zorka.core.spy.plugins.UtilFnProcessor;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Debug and warning lines of spy processors do not throw on an application value that cannot be printed.
 * <p>
 * Such a value must stay out of assertion messages, hence {@code assertTrue(a == b)} for records and values.
 */
public class UnprintableValueUnitTest extends BytecodeInstrumentationFixture {

    private static final Integer DEFAULT_LEVEL = null;
    private static final Integer DEBUG = LocationAwareLogger.DEBUG_INT;

    private final Object hostile = new GlueFixtures.Hostile();

    /**
     * Runs the action with the given log level (or the current one) set on the given loggers
     * and returns the lines they have logged.
     */
    private static List<String> logged(Integer level, Runnable action, Class<?>... classes) {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        ZorkaTrapperLogger[] loggers = new ZorkaTrapperLogger[classes.length];
        int[] oldLevels = new int[classes.length];
        List<String> tags = new ArrayList<String>();

        for (int i = 0; i < classes.length; i++) {
            loggers[i] = (ZorkaTrapperLogger) LoggerFactory.getLogger(classes[i]);
            oldLevels[i] = loggers[i].getLogLevel();
            if (level != null) loggers[i].setLogLevel(level);
            tags.add(classes[i].getSimpleName());
        }

        try {
            action.run();

            List<String> lines = new ArrayList<String>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (tags.contains(m.getTag())) lines.add(m.getMsg());
            }
            return lines;
        } finally {
            for (int i = 0; i < classes.length; i++) loggers[i].setLogLevel(oldLevels[i]);
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }


    /** Processes the record, checks that the very same record comes back and returns the logged lines. */
    private static List<String> passes(Integer level, final SpyProcessor processor,
                                       final Map<String, Object> record, Class<?>... classes) {
        return logged(level, () -> assertTrue(processor.process(record) == record), classes);
    }


    private static Map<String, Object> record(Object... kv) {
        return ZorkaUtil.map(kv);
    }


    @Test
    public void getterProcessorStoresUnprintableValue() {
        GetterProcessor processor = new GetterProcessor("E0", "X");
        Map<String, Object> rec = record("E0", hostile);

        List<String> lines = passes(DEBUG, processor, rec, GetterProcessor.class);

        assertTrue(rec.get("X") == hostile);
        assertEquals(Arrays.asList("Final result: '<ERR: hostile>' stored to slot X"), lines);
        assertEquals(Arrays.asList("Final result: 'v' stored to slot X"),
                passes(DEBUG, processor, record("E0", "v"), GetterProcessor.class));
    }


    @Test
    public void setFilterProcessorFiltersUnprintableValue() {
        // the candidates are printed when the processor is made, so the unprintable one comes later
        Set<Object> with = new HashSet<Object>(), without = new HashSet<Object>();
        SetFilterProcessor in = new SetFilterProcessor("E0", false, with);
        SetFilterProcessor notIn = new SetFilterProcessor("E0", false, without);
        SetFilterProcessor invertedIn = new SetFilterProcessor("E0", true, with);
        SetFilterProcessor invertedNotIn = new SetFilterProcessor("E0", true, without);
        with.add(hostile);
        with.add("a");

        String printed = "pass(<ERR: hostile>:" + GlueFixtures.Hostile.class.getName() + ") -> ";
        assertEquals(Arrays.asList(printed + "true"),
                passes(DEBUG, in, record("E0", hostile), SetFilterProcessor.class));
        assertEquals(Arrays.asList(printed + "false"), dropped(notIn, record("E0", hostile)));
        assertEquals(Arrays.asList(printed + "false"), dropped(invertedIn, record("E0", hostile)));
        assertEquals(Arrays.asList(printed + "true"),
                passes(DEBUG, invertedNotIn, record("E0", hostile), SetFilterProcessor.class));

        assertEquals(Arrays.asList("pass(a:java.lang.String) -> true"),
                passes(DEBUG, in, record("E0", "a"), SetFilterProcessor.class));
    }


    private static List<String> dropped(final SpyProcessor processor, final Map<String, Object> record) {
        return logged(DEBUG, () -> assertTrue(processor.process(record) == null), SetFilterProcessor.class);
    }


    @Test
    public void setFilterProcessorFiltersNullValue() {
        Set<Object> candidates = new HashSet<Object>(Arrays.asList("a"));

        assertEquals(Arrays.asList("pass(null:null) -> false"),
                dropped(new SetFilterProcessor("E0", false, candidates), record()));
        assertEquals(Arrays.asList("pass(null:null) -> true"),
                passes(DEBUG, new SetFilterProcessor("E0", true, candidates), record(), SetFilterProcessor.class));
    }


    @Test
    public void utilFnProcessorSkipsUnprintableValue() {
        UtilFnProcessor[] processors = { UtilFnProcessor.strTimeFn("D", "E0"), UtilFnProcessor.strClockFn("D", "E0") };

        for (UtilFnProcessor processor : processors) {
            Map<String, Object> rec = record("E0", hostile);
            assertEquals(Arrays.asList("Cannot process value <ERR: hostile>: must be of type Long."),
                    passes(DEBUG, processor, rec, UtilFnProcessor.class));
            assertNull(rec.get("D"));

            passes(DEFAULT_LEVEL, processor, rec, UtilFnProcessor.class);
            assertNull(rec.get("D"));

            assertEquals(Arrays.asList("Cannot process value v: must be of type Long."),
                    passes(DEBUG, processor, record("E0", "v"), UtilFnProcessor.class));
        }
    }


    @Test
    public void spyStateShelfProcessorShelvesUnprintableKeyAndData() {
        SpyStateShelf shelf = new SpyStateShelf();
        SpyStateShelfProcessor shelve = new SpyStateShelfProcessor(shelf, "K", 1000, true, false, "V");
        SpyStateShelfProcessor unshelve = new SpyStateShelfProcessor(shelf, "K", 1000, false, false, "V");
        Object data = new GlueFixtures.Hostile();
        Class<?>[] loggers = { SpyStateShelfProcessor.class, SpyStateShelf.class };
        String prefix = "[" + shelf + "] ";

        assertEquals(Arrays.asList(
                        "Shelving: k=<ERR: hostile>, data=<ERR: hostile>",
                        prefix + "Shelving: <ERR: hostile> obj=<ERR: hostile>"),
                passes(DEBUG, shelve, record("K", hostile, "V", data), loggers));

        Map<String, Object> rec = record("K", hostile);
        assertEquals(Arrays.asList(prefix + "Unshelving: <ERR: hostile>, obj=<ERR: hostile>"),
                passes(DEBUG, unshelve, rec, loggers));
        assertTrue(rec.get("V") == data);

        String warning = "Unable to find object with key=<ERR: hostile>";
        assertEquals(Arrays.asList(prefix + "Unshelving: <ERR: hostile>, obj=null", warning),
                passes(DEBUG, unshelve, record("K", hostile), loggers));
        assertEquals(Arrays.asList(warning),
                passes(DEFAULT_LEVEL, unshelve, record("K", hostile), SpyStateShelfProcessor.class));
    }


    @Test
    public void spyStateShelfProcessorPrintsPrintableKeyAndData() {
        SpyStateShelf shelf = new SpyStateShelf();
        SpyStateShelfProcessor shelve = new SpyStateShelfProcessor(shelf, "K", 1000, true, false, "V");
        SpyStateShelfProcessor unshelve = new SpyStateShelfProcessor(shelf, "K", 1000, false, false, "V");
        Class<?>[] loggers = { SpyStateShelfProcessor.class, SpyStateShelf.class };
        String prefix = "[" + shelf + "] ";

        List<String> lines = passes(DEBUG, shelve, record("K", "k", "V", "v"), loggers);

        // the shelved data carries the time of shelving
        String data = lines.get(0).substring("Shelving: k=k, data=".length());
        assertTrue(data, data.matches("SD\\(tst=\\d+, tmo=1000, data=\\[v\\]\\)"));
        assertEquals(Arrays.asList("Shelving: k=k, data=" + data, prefix + "Shelving: k obj=" + data), lines);

        assertEquals(Arrays.asList(prefix + "Unshelving: k, obj=" + data),
                passes(DEBUG, unshelve, record("K", "k"), loggers));
        assertEquals(Arrays.asList(prefix + "Unshelving: k, obj=null", "Unable to find object with key=k"),
                passes(DEBUG, unshelve, record("K", "k"), loggers));
    }


    @Test
    public void traceAttrProcessorStoresUnprintableValue() {
        TraceAttrProcessor processor = new TraceAttrProcessor(symbols, tracerObj,
                TraceAttrProcessor.FIELD_GETTING_PROCESSOR, null, ZorkaUtil.<String, String>constMap("SQL", "SQL"));
        String stored = "' stored as trace attribute SQL (classId= 0 methodId=0 signatureId=0)";

        assertEquals(Arrays.asList("Value: '<ERR: hostile>" + stored),
                passes(DEBUG, processor, record("SQL", hostile), TraceAttrProcessor.class));
        assertEquals(symbols.symbolId("SQL"), (int) traceBuilder.<Integer>get(0, "attrId"));
        assertTrue(traceBuilder.<Object>get(0, "attrVal") == hostile);

        assertEquals(Arrays.asList("Value: 'v" + stored),
                passes(DEBUG, processor, record("SQL", "v"), TraceAttrProcessor.class));
    }
}
