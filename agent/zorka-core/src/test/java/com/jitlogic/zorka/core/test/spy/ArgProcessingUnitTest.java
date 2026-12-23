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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.plugins.*;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.*;

import static com.jitlogic.zorka.core.spy.SpyLib.*;

import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class ArgProcessingUnitTest extends ZorkaFixture {

    private Map<String, Object> record;

    @Before
    public void setUp() {
        SpyDefinition sdef = spy.instance("x");
        SpyContext ctx = new SpyContext(sdef, "some.Class", "someMethod", "()V", 1);
        record = ZorkaUtil.map(".CTX", ctx, ".STAGE", 0, ".STAGES", 0);
    }


    @Test
    public void testTrivialStringFormatArgProcessing() throws Exception {
        SpyProcessor proc = spy.format("E0", "len=${E0.length()}");
        record.put("E0", "oja!");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        proc.process(record);

        assertEquals("len=4", record.get("E0"));
    }

    @Test
    public void testTrivialStringFormatWithLimit() throws Exception {
        SpyProcessor proc = spy.format("S", "1234567890", 5);
        proc.process(record);
        assertEquals("12345", record.get("S"));
    }

    @Test
    public void testConstantAndSingleFieldFormatsAreNotCopied() {
        String constant = "kafka", value = "oja!";
        record.put("E0", value);

        spy.format("C", constant).process(record);
        spy.format("F", "${E0}").process(record);

        assertSame(constant, record.get("C"));
        assertSame(value, record.get("F"));
    }


    @Test
    public void testMalformedTemplateDoesNotFailTheConstructor() {
        spy.format("E0", "${E0~}");
        tracer.asyncBegin("${E0~}", "KEY");
        tracer.asyncBeginFrom("${E0~}", "KEY", null, null);
        tracer.resume("KEY", "${E0~}");
    }


    @Test
    public void testTrivialGetterArgProcessing() throws Exception {
        SpyProcessor proc = new GetterProcessor("E0", "E0", "length()");
        record.put("E0", "oja!");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        proc.process(record);

        assertEquals(4, record.get("E0"));
    }


    @Test
    public void testFilterNullVal() throws Exception {
        SpyProcessor proc = new RegexFilterProcessor("E0", "[a-z]+");
        record.put("E0", null);

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        assertNull(proc.process(record));
    }


    @Test
    public void testFilterPositiveVal() throws Exception {
        SpyProcessor proc = new RegexFilterProcessor("E0", "[a-z]+");
        record.put("E0", "abc");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        assertNotNull(proc.process(record));
    }


    @Test
    public void testFilterNegativeVal() throws Exception {
        SpyProcessor proc = new RegexFilterProcessor("E0", "[a-z]+");
        record.put("E0", "123");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        assertNull(proc.process(record));
    }


    @Test
    public void testFilterOutPositiveVal() throws Exception {
        SpyProcessor proc = new RegexFilterProcessor("E0", "[a-z]+", true);
        record.put("E0", "abc");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        assertNull(proc.process(record));
    }


    @Test
    public void testFilterOutNegativeVal() throws Exception {
        SpyProcessor proc = new RegexFilterProcessor("E0", "[a-z]+", true);
        record.put("E0", "123");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        assertNotNull(proc.process(record));
    }


    @Test
    public void testMethodCallProcessing() throws Exception {
        SpyProcessor proc = new MethodCallingProcessor("E0", "E0", "length");
        record.put("E0", "oja!");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        proc.process(record);

        assertEquals(4, record.get("E0"));
    }


    @Test
    public void testMethodCallProcessingWithOneArg() throws Exception {
        SpyProcessor proc = new MethodCallingProcessor("E0", "E0", "substring", 1);
        record.put("E0", "oja!");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        proc.process(record);

        assertEquals("ja!", record.get("E0"));
    }


    @Test
    public void testOverloadedMethodCallProcessingWithTwoArgs() throws Exception {
        SpyProcessor proc = new MethodCallingProcessor("E0", "E0", "substring", 1, 3);
        record.put("E0", "oja!");

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        proc.process(record);

        assertEquals("ja", record.get("E0"));
    }

    private void checkHRT(String expected, String url) {
        SpyProcessor sp = new RegexFilterProcessor("E0", "E0", "^(https?://[^/]+/[^/]+).*$", "${1}", true);
        record.put("E0", url);

        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        sp.process(record);

        assertEquals(expected, record.get("E0"));
    }


    @Test
    public void testRegexFilterTransformHttpReq() {
        checkHRT("http://jitlogic.com/zorka", "http://jitlogic.com/zorka/some/page.html");
    }


    @Test
    public void testRegexFilterTransformHttpsReq() {
        checkHRT("https://jitlogic.com/zorka", "https://jitlogic.com/zorka/some/page.html");
    }


    @Test
    public void testRegexFilterTransformShortUrl() {
        checkHRT("https://jitlogic.com", "https://jitlogic.com");
    }


    @Test
    public void testFilterNoMatchWithDefVal() {
        SpyProcessor sp = new RegexFilterProcessor("E0", "E0", "^a(.*)", "${0}", "???");

        record.put("E0", "xxx");
        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        sp.process(record);
        assertEquals("???", record.get("E0"));
    }


    private boolean scmp(Object a, String op, Object b) {
        SpyProcessor sp = ComparatorProcessor.scmp("E0", op, "E1");
        record.put("E0", a);
        record.put("E1", b);
        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);
        return null != sp.process(record);
    }


    @Test
    public void testScmpProc() {
        assertEquals(true, scmp(1, EQ, 1));
        assertEquals(false, scmp(1, NE, 1));
        assertEquals(true, scmp(null, EQ, null));
        assertEquals(true, scmp(1L, EQ, 1));
        assertEquals(true, scmp(2, GT, 1));
        assertEquals(true, scmp(1, LT, 2));
        assertEquals(true, scmp(1.0, GE, 1.0));
        assertEquals(false, scmp(1.0011, EQ, 1.0));
        assertEquals(true, scmp(1.0011, GT, 1.0));
        assertEquals(true, scmp(1.0001, EQ, 1.0));

        assertEquals(true, scmp("oja!", EQ, "oja!"));
        assertEquals(false, scmp("oja!", EQ, "oje!"));
    }


    private boolean vcmp(Object a, String op, Object v) {
        SpyProcessor sp = ComparatorProcessor.vcmp("E0", op, v);
        record.put("E0", a);
        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << SpyLib.ON_ENTER));
        record.put(".STAGE", SpyLib.ON_ENTER);

        return null != sp.process(record);
    }


    @Test
    public void testVcmpProc() {
        assertEquals(true, vcmp(1, EQ, 1));
        assertEquals(false, vcmp(1, NE, 1));
        assertEquals(true, vcmp(null, EQ, null));
        assertEquals(true, vcmp(1L, EQ, 1));
        assertEquals(true, vcmp(2, GT, 1));
        assertEquals(true, vcmp(1, LT, 2));
        assertEquals(true, vcmp(1.0, GE, 1.0));
        assertEquals(false, vcmp(1.0011, EQ, 1.0));
        assertEquals(true, vcmp(1.0011, GT, 1.0));
        assertEquals(true, vcmp(1.0001, EQ, 1.0));

        assertEquals(true, vcmp("oja!", EQ, "oja!"));
        assertEquals(false, vcmp("oja!", EQ, "oje!"));
    }


    @Test
    public void testVcmpNotEqualOnNonNumbers() {
        assertEquals(true, vcmp("x", NE, null));
        assertEquals(false, vcmp(null, NE, null));
        assertEquals(true, vcmp(null, NE, "x"));
        assertEquals(true, vcmp("oja!", NE, "oje!"));
        assertEquals(false, vcmp("oja!", NE, "oja!"));
    }


    @Test
    public void testTdiffProc() {
        SpyProcessor sp = new TimeDiffProcessor("T1", "T2", "T");
        Map<String, Object> in = ZorkaUtil.map("T1", 10L, "T2", 30L);
        Map<String, Object> out = sp.process(in);

        assertEquals(20L, out.get("T"));
    }


    @Test
    public void testThreadLocalSet() {
        ThreadLocal tl = new ThreadLocal();
        ThreadLocalProcessor tp = new ThreadLocalProcessor("S", ThreadLocalProcessor.SET, tl, null);
        Map<String, Object> rec = ZorkaUtil.map("S", "abc");
        assertEquals("processor should pass record without changes", rec, tp.process(rec));
        assertEquals("abc", tl.get());
    }

    @Test
    public void testThreadLocalSetCondTL() {
        ThreadLocal<Object> tl = new ThreadLocal<Object>(), tc = new ThreadLocal<Object>();
        ThreadLocalProcessor tp = new ThreadLocalProcessor("S", ThreadLocalProcessor.SET, tl, tc);
        Map<String,Object> rec = ZorkaUtil.map("S", "abc");
        tp.process(rec);
        assertNull(tl.get());
        tc.set(false);
        tp.process(rec);
        assertNull(tl.get());
        tc.set(true);
        tp.process(rec);
        assertEquals("abc", tl.get());
    }

    @Test
    public void testThreadLocalSetCondAR() {
        ThreadLocal<Object> tl = new ThreadLocal<Object>();
        AtomicReference<Object> tc = new AtomicReference<Object>();
        ThreadLocalProcessor tp = new ThreadLocalProcessor("S", ThreadLocalProcessor.SET, tl, tc);
        Map<String,Object> rec = ZorkaUtil.map("S", "abc");
        tp.process(rec);
        assertNull(tl.get());
        tc.set(true);
        tp.process(rec);
        assertEquals("abc", tl.get());
    }

    @Test
    public void testThreadLocalSetCondF() {
        ThreadLocal<Object> tl = new ThreadLocal<Object>();
        ThreadLocalProcessor tp = new ThreadLocalProcessor("S", ThreadLocalProcessor.SET, tl, "C");
        Map<String,Object> rec = ZorkaUtil.map("S", "abc");
        tp.process(rec);
        assertNull(tl.get());
        rec.put("C", true);
        tp.process(rec);
        assertEquals("abc", tl.get());
    }

    @Test
    public void testThreadLocalGet() {
        ThreadLocal<Object> tl = new ThreadLocal<Object>();
        tl.set("abc");
        ThreadLocalProcessor tp = new ThreadLocalProcessor("S", ThreadLocalProcessor.GET, tl, null, "length()");
        Map<String, Object> rec = tp.process(new HashMap<String, Object>());
        assertEquals(3, rec.get("S"));
    }


    @Test
    public void testThreadLocalReset() {
        ThreadLocal tl = new ThreadLocal();
        tl.set("abc");
        ThreadLocalProcessor tp = new ThreadLocalProcessor(null, ThreadLocalProcessor.REMOVE, tl, null);
        tp.process(new HashMap<String, Object>());
        assertNull(tl.get());
    }


    @Test
    public void testFilterDecider() {
        TraceFilterProcessor p = (TraceFilterProcessor) tracer.filterBy("TEST", false,
                util.set(100, 200), util.set(500, 503), util.set(401, 404));
        assertTrue(p.decide(100));
        assertFalse(p.decide(500));
        assertNull(p.decide(401));
        assertFalse(p.decide(403));
    }


    @Test
    public void testLogicalAndFilter() {
        SpyProcessor f1 = spy.and(
                spy.vcmp("X", "==", "a"),
                spy.vcmp("Y", "==", "b"));

        record.put("X", "a");
        record.put("Y", "b");
        assertNotNull(f1.process(record));

        record.put("X", "b");
        assertNull(f1.process(record));

        record.put("Y", "a");
        assertNull(f1.process(record));
    }


    @Test
    public void testLogicalOrFilter() {
        SpyProcessor f1 = spy.or(
                spy.vcmp("X", "==", "a"),
                spy.vcmp("Y", "==", "b"));

        record.put("X", "a");
        record.put("Y", "b");
        assertNotNull(f1.process(record));

        record.put("X", "b");
        assertNotNull(f1.process(record));

        record.put("Y", "a");
        assertNull(f1.process(record));
    }


    @Test
    public void testSubchainFilter() {
        SpyProcessor f1 = spy.subchain(
                spy.vcmp("X", "==", "a"),
                spy.vcmp("Y", "==", "b"));

        record.put("X", "a");
        record.put("Y", "b");
        assertNotNull(f1.process(record));

        record.put("X", "b");
        assertNotNull(f1.process(record));

        record.put("Y", "a");
        assertNotNull(f1.process(record));
    }

    @Test
    public void testSimpleCrc32Sum() {
        Map<String, Object> rec = ZorkaUtil.map("VAL", "ABCD");
        SpyProcessor proc = spy.crc32sum("SUM", "VAL");

        proc.process(rec);

        assertEquals("db1720a5", rec.get("SUM"));
    }

    @Test
    public void testSimpleCrc32SumOfCustomType() {
        Map<String, Object> rec = ZorkaUtil.map("VAL", 1234);
        SpyProcessor proc = spy.crc32sum("SUM", "VAL");

        proc.process(rec);

        assertEquals("9be3e0a3", rec.get("SUM"));
    }

    @Test
    public void testLimitedCrc32Sum() {
        Map<String, Object> rec = ZorkaUtil.map("VAL", "ABCD");
        SpyProcessor proc = spy.crc32sum("SUM", "VAL", 4);

        proc.process(rec);

        assertEquals("db17", rec.get("SUM"));
    }

    @Test
    public void testSimpleMd5Sum() {
        Map<String, Object> rec = ZorkaUtil.map("VAL", "ABCD");
        SpyProcessor proc = spy.md5sum("SUM", "VAL");

        proc.process(rec);

        assertEquals("cb08ca4a7bb5f9683c19133a84872ca7", rec.get("SUM"));
    }

    @Test
    public void testSimpleSha1Sum() {
        Map<String, Object> rec = ZorkaUtil.map("VAL", "ABCD");
        SpyProcessor proc = spy.sha1sum("SUM", "VAL");

        proc.process(rec);

        assertEquals("fb2f85c88567f3c8ce9b799c7c54642d0c7b41f6", rec.get("SUM"));
    }


    // Values whose toString() throws or returns null (005-SPRING-MON/F-SPY-CONVERT-PRINT).
    // Records are compared with == : a failed assertEquals would print a value that cannot be printed.

    /** castString() gives "<ERR: hostile>" for it. */
    private static Object hostile() {
        return new GlueFixtures.Hostile();
    }

    private static Object thrower(final String msg) {
        return new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException(msg);
            }
        };
    }

    private static Object nullString() {
        return new Object() {
            @Override
            public String toString() {
                return null;
            }
        };
    }

    @Test
    public void testRegexFilterKeepsRecordOfUnprintableValueThatMatches() {
        Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
        assertTrue(new RegexFilterProcessor("E0", "<ERR.*").process(rec) == rec);
        assertTrue(new RegexFilterProcessor("E0", "<ERR.*", true).process(rec) == null);
    }

    @Test
    public void testRegexFilterDropsUnprintableValueThatDoesNotMatch() {
        assertNull(new RegexFilterProcessor("E0", "[a-z]+").process(ZorkaUtil.map("E0", hostile())));

        Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
        assertTrue(new RegexFilterProcessor("E0", "[a-z]+", true).process(rec) == rec);
    }

    @Test
    public void testRegexTransformOfUnprintableValue() {
        Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
        SpyProcessor proc = new RegexFilterProcessor("E0", "D", "<ERR: (.*)>", "${1}", true).transform("T", "${0}");

        assertTrue(proc.process(rec) == rec);
        assertEquals("hostile", rec.get("D"));
        assertEquals("<ERR: hostile>", rec.get("T"));
    }

    @Test
    public void testRegexTransformKeepsDollarOfUnprintableTextLiteral() {
        Map<String, Object> rec = ZorkaUtil.map("E0", thrower("a.Foo$Bar"));
        SpyProcessor proc = new RegexFilterProcessor("E0", "D", "<ERR: (.*)>", "${1}", true);

        assertTrue(proc.process(rec) == rec);
        assertEquals("a.Foo$Bar", rec.get("D"));
    }

    @Test
    public void testRegexTransformWithoutMatchOfUnprintableValue() {
        Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
        assertTrue(new RegexFilterProcessor("E0", "D", "^x(.*)", "${1}", "def").process(rec) == rec);
        assertEquals("def", rec.get("D"));

        assertNull(new RegexFilterProcessor("E0", "D", "^x(.*)", "${1}", true).process(ZorkaUtil.map("E0", hostile())));

        rec = ZorkaUtil.map("E0", hostile());
        assertTrue(new RegexFilterProcessor("E0", "D", "^x(.*)", "${1}", false).process(rec) == rec);
        assertFalse(rec.containsKey("D"));
    }

    @Test
    public void testChecksumOfUnprintableValue() {
        Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
        assertTrue(spy.crc32sum("SUM", "E0").process(rec) == rec);
        assertEquals(ZorkaUtil.crc32("<ERR: hostile>"), rec.get("SUM"));

        rec = ZorkaUtil.map("E0", hostile());
        assertTrue(spy.md5sum("SUM", "E0").process(rec) == rec);
        assertEquals(ZorkaUtil.md5("<ERR: hostile>"), rec.get("SUM"));

        rec = ZorkaUtil.map("E0", hostile());
        assertTrue(spy.sha1sum("SUM", "E0").process(rec) == rec);
        assertEquals(ZorkaUtil.sha1("<ERR: hostile>"), rec.get("SUM"));
    }

    @Test
    public void testUnprintableValueWithNullToStringIsTextNull() {
        Map<String, Object> rec = ZorkaUtil.map("E0", nullString());
        assertTrue(new RegexFilterProcessor("E0", "null").process(rec) == rec);

        rec = ZorkaUtil.map("E0", nullString());
        assertTrue(spy.crc32sum("SUM", "E0").process(rec) == rec);
        assertEquals(ZorkaUtil.crc32("null"), rec.get("SUM"));
    }

    @Test
    public void testStringMatcherTreatsUnprintableValueAsNonString() {
        for (Object v : new Object[] { hostile(), thrower("a.Foo$Bar"), 1 }) {
            Map<String, Object> rec = ZorkaUtil.map("E0", v);
            assertNull(new StringMatcherProcessor("E0", Arrays.asList("x"), null).process(rec));

            rec = ZorkaUtil.map("E0", v);
            assertTrue(new StringMatcherProcessor("E0", null, Arrays.asList("x")).process(rec) == rec);
        }
    }

    @Test
    public void testRegexFilterDebugLogDoesNotPrintUnprintableValue() {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        ZorkaTrapperLogger logger = (ZorkaTrapperLogger) LoggerFactory.getLogger(RegexFilterProcessor.class);
        int oldLevel = logger.getLogLevel();
        logger.setLogLevel(LocationAwareLogger.DEBUG_INT);

        try {
            Map<String, Object> rec = ZorkaUtil.map("E0", hostile());
            assertTrue(new RegexFilterProcessor("E0", "<ERR.*").process(rec) == rec);

            rec = ZorkaUtil.map("E0", hostile());
            assertTrue(new RegexFilterProcessor("E0", "D", "<ERR: (.*)>", "${1}", true).process(rec) == rec);
            assertEquals("hostile", rec.get("D"));
        } finally {
            logger.setLogLevel(oldLevel);
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }
}
