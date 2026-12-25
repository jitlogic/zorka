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

package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckNotSupported;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckQueryItem;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckResult;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveRequest;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;

import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckResponse;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Properties;

import static org.junit.Assert.*;

public class ZabbixActiveUnitTest {


    private static ActiveCheckQueryItem acqi(String key, int delay, int lastlogsize, int mtime) {
        ActiveCheckQueryItem itm = new ActiveCheckQueryItem();

        itm.setKey(key);
        itm.setDelay(delay);
        itm.setLastlogsize(lastlogsize);
        itm.setMtime(mtime);

        return itm;
    }


    public static ActiveCheckResponse acr(String response, ActiveCheckQueryItem...data) {
        ActiveCheckResponse resp = new ActiveCheckResponse();
        resp.setResponse(response);
        resp.setData(Arrays.asList(data));
        return resp;
    }


    @Test
    public void testSerializeDeserializeActiveCheckQueryItem() {
        ActiveCheckQueryItem itm1 = acqi("test", 1, 2, 3);
        String json = new JSONWriter(false).write(itm1);
        assertEquals("{\"delay\":1,\"key\":\"test\",\"lastlogsize\":2,\"mtime\":3}", json);

        ActiveCheckQueryItem itm2 = new JSONReader().read(json, ActiveCheckQueryItem.class);
        assertEquals(itm1, itm2);
    }


    @Test
    public void testSerializeDeserializeActiveCheckResponse() {
        ActiveCheckResponse res1 = acr("test.response",
            acqi("test1", 11, 12, 13),
            acqi("test2", 21, 22, 23));
        String json = new JSONWriter(false).write(res1);
        assertEquals("{\"data\":[{\"delay\":11,\"key\":\"test1\",\"lastlogsize\":12,\"mtime\":13},{\"delay\":21,\"key\":\"test2\",\"lastlogsize\":22,\"mtime\":23}],\"response\":\"test.response\"}", json);

        ActiveCheckResponse res2 = new JSONReader().read(json, ActiveCheckResponse.class);
        assertEquals(res1, res2);
    }

    @Test
    public void testParseBigActiveCheckResponse() throws Exception {
        String json = new String(CoreTestUtil.readResource("zabbix/testActiveRequest.json"));
        ActiveCheckResponse resp = new JSONReader().read(json, ActiveCheckResponse.class);
        assertNotNull("No response parsed.", resp);
        assertNotNull("No data array in response.", resp.getData());
        assertEquals(31, resp.getData().size());

        for (ActiveCheckQueryItem q : resp.getData()) {
            assertNotNull(q.getKey());
            assertTrue(q.getKey().length() > 0);
            assertTrue(q.getDelay() > 0);
            assertTrue(q.getLastlogsize() == 0);
            assertTrue(q.getMtime() == 0);
        }
    }

    @Test
    public void testEmptyItemIsReadAsItemWithoutKeyAndReplyIsKept() {
        ActiveCheckResponse resp = new JSONReader().read("{\"response\":\"success\",\"data\":[{}]}",
            ActiveCheckResponse.class);
        assertNotNull("Reply with an empty item was dropped.", resp);
        assertEquals("success", resp.getResponse());
        assertEquals(1, resp.getData().size());
        assertNull(resp.getData().get(0).getKey());
    }

    @Test
    public void testItemAfterEmptyItemIsKept() {
        ActiveCheckResponse resp = new JSONReader().read(
            "{\"response\":\"success\",\"data\":[{},{\"key\":\"k\",\"delay\":30}]}", ActiveCheckResponse.class);
        assertEquals(2, resp.getData().size());
        assertNull(resp.getData().get(0).getKey());
        assertEquals("k", resp.getData().get(1).getKey());
        assertEquals(30, resp.getData().get(1).getDelay());
    }

    /** Delay of an item parsed with this raw JSON value as its "delay" (null: the item has none). */
    private static int parsedDelay(String delay) {
        String json = "{\"key\":\"k\"" + (delay != null ? ",\"delay\":" + delay : "") + "}";
        return new JSONReader().read(json, ActiveCheckQueryItem.class).getDelay();
    }

    @Test
    public void testDelayIsReadAsSeconds() {
        assertEquals(30, parsedDelay("30"));
        assertEquals(30, parsedDelay("\"30\""));
        assertEquals(30, parsedDelay("\"30s\""));
        assertEquals(300, parsedDelay("\"5m\""));
        assertEquals(7200, parsedDelay("\"2h\""));
        assertEquals(86400, parsedDelay("\"1d\""));
        assertEquals(604800, parsedDelay("\"1w\""));
    }

    @Test
    public void testUnusableDelayIsReadAsZero() {
        for (String delay : new String[]{null, "null", "0", "-1", "\"x\"", "\"\"", "\"30s;10s/1-5,09:00-18:00\"",
            "\"md1h9\"", "\"99999999999999999999w\"", "\"3551w\""}) {
            assertEquals("delay " + delay, 0, parsedDelay(delay));
        }
    }

    private static ActiveCheckResult result(String key, String value) {
        ActiveCheckResult r = new ActiveCheckResult();
        r.setHost("h");
        r.setKey(key);
        r.setValue(value);
        r.setClock(100);
        return r;
    }

    @Test
    public void testAgentDataOfNormalResultHasNoState() {
        ArrayList<ActiveCheckResult> results = new ArrayList<ActiveCheckResult>();
        results.add(result("k", "v"));

        assertEquals("{\"clock\":200,\"data\":[{\"clock\":100,\"host\":\"h\",\"key\":\"k\",\"lastlogsize\":0,"
            + "\"value\":\"v\"}],\"request\":\"agent data\"}", ZabbixUtils.createAgentData(results, 200));
    }

    @Test
    public void testAgentDataOfNotSupportedResultHasStateAndMessage() {
        ArrayList<ActiveCheckResult> results = new ArrayList<ActiveCheckResult>();
        results.add(new ActiveCheckNotSupported("h", "k", "unknown key", 100));

        assertEquals("{\"clock\":200,\"data\":[{\"clock\":100,\"host\":\"h\",\"key\":\"k\",\"lastlogsize\":0,"
            + "\"state\":1,\"value\":\"unknown key\"}],\"request\":\"agent data\"}",
            ZabbixUtils.createAgentData(results, 200));
    }

    /** A Zabbix frame built by hand: "ZBXD" 0x01, the body length in bytes (8 bytes, little endian), UTF-8 body. */
    private static byte[] frame(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(13 + bytes.length).order(ByteOrder.LITTLE_ENDIAN)
            .put(new byte[]{'Z', 'B', 'X', 'D', 1}).putLong(bytes.length).put(bytes).array();
    }

    @Test
    public void testDecodeReplyWithNonAsciiKey() throws Exception {
        byte[] reply = frame("{\"response\":\"success\",\"data\":[{\"key\":\"czujnik-zażółć\",\"delay\":30}]}");

        String json = ZabbixUtils.decode(new ByteArrayInputStream(reply));

        ActiveCheckResponse resp = new JSONReader().read(json, ActiveCheckResponse.class);
        assertEquals("czujnik-zażółć", resp.getData().get(0).getKey());
    }

    private static final String TWO_LINE_BODY =
        "{\"response\":\"success\",\"data\":[\n{\"key\":\"czujnik-zażółć\",\"delay\":30}]}";

    @Test
    public void testDecodeFramedReplyIsReadInFull() throws Exception {
        // control: a framed reply is read to its declared length
        assertEquals(TWO_LINE_BODY, ZabbixUtils.decode(new ByteArrayInputStream(frame(TWO_LINE_BODY))));
    }

    @Test
    public void testDecodeReplyWithoutHeaderIsReadInFull() throws Exception {
        byte[] reply = TWO_LINE_BODY.getBytes(StandardCharsets.UTF_8);

        assertEquals(TWO_LINE_BODY, ZabbixUtils.decode(new ByteArrayInputStream(reply)));
    }

    @Test
    public void testDecodeFramedReplyWithNegativeLengthIsNull() throws Exception {
        byte[] reply = frame("abc");
        reply[12] = (byte) 0x80; // top bit of the 8-byte length set

        assertNull(ZabbixUtils.decode(new ByteArrayInputStream(reply)));
    }

    @Test
    public void testDecodeFramedReplyWithAllOnesLengthIsNull() throws Exception {
        byte[] reply = frame("abc");
        Arrays.fill(reply, 5, 13, (byte) 0xff);

        assertNull(ZabbixUtils.decode(new ByteArrayInputStream(reply)));
    }

    @Test
    public void testDecodeDropsOneTrailingNewline() throws Exception {
        assertEquals("abc", ZabbixUtils.decode(new ByteArrayInputStream(frame("abc\n"))));
        assertEquals("abcdef\n", ZabbixUtils.decode(new ByteArrayInputStream("abcdef\n\n".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    public void testRequestWithNonAsciiKeyIsWrittenAsUtf8() {
        // the emoji takes 4 bytes in UTF-8 and 2 chars in Java
        String request = "{\"request\":\"agent data\",\"data\":[{\"key\":\"czujnik-zażółć\",\"value\":\"😀\"}]}";

        assertArrayEquals(frame(request), ZabbixUtils.zbx_format(request));
    }

    /** One active check exchange, on a connection of its own as the agent does it. */
    private static ActiveCheckResponse activeChecks(int port) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            ZabbixActiveRequest request = new ZabbixActiveRequest(socket, new ZorkaConfig(new Properties()));
            request.sendActiveMessage("test", null);
            return request.getActiveResponse();
        }
    }

    @Test(timeout = 10000)
    public void testTooDeeplyNestedReplyIsDroppedAndNextOneIsRead() throws Exception {
        // brackets are closed, as a cut reply gives null anyway; over 16384 bytes it would not be parsed at all
        String deep = String.join("", Collections.nCopies(8000, "["))
            + String.join("", Collections.nCopies(8000, "]"));
        try (FakeZabbixActiveServer server = new FakeZabbixActiveServer("system.uptime")) {
            server.queueReplies(ZabbixUtils.zbx_format("{\"response\":\"success\",\"data\":[],\"x\":" + deep + "}"));

            assertNull(activeChecks(server.port()));
            assertEquals("system.uptime", activeChecks(server.port()).getData().get(0).getKey());
        }
    }

    @Test
    public void testHeaderlessReplyIsReadUpToMaxRequestLength() throws Exception {
        ZabbixUtils.setMaxRequestLength(16384);
        String atLimit = String.join("", Collections.nCopies(16384, "x"));

        assertEquals(atLimit, ZabbixUtils.decode(new ByteArrayInputStream(atLimit.getBytes(StandardCharsets.UTF_8))));
        assertNull(ZabbixUtils.decode(new ByteArrayInputStream((atLimit + "x").getBytes(StandardCharsets.UTF_8))));
    }

    @Test(timeout = 10000)
    public void testHeaderlessReplyIsReadOverSocket() throws Exception {
        String reply = "{\"response\":\"success\",\"data\":[{\"key\":\"system.uptime\",\"delay\":30}]}";
        try (FakeZabbixActiveServer server = new FakeZabbixActiveServer("system.uptime")) {
            server.queueReplies(reply.getBytes(StandardCharsets.UTF_8));

            assertEquals("system.uptime", activeChecks(server.port()).getData().get(0).getKey());
        }
    }

}
