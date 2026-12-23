package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpEncoder;
import com.jitlogic.zorka.common.http.HttpMessage;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** Responses written by one encoder, as a kept-alive connection writes them: each one must be complete. */
public class HttpEncoderUnitTest {

    private static final Pattern CONTENT_LENGTH = Pattern.compile("\r\nContent-Length: (\\d+)\r\n");

    @Test
    public void everyResponseOnOneEncoderIsComplete() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        HttpEncoder enc = new HttpEncoder(new HttpConfig(), "", baos);
        String[][] cases = { {"200", "hello"}, {"404", "Page not found."}, {"500", "boom"} };

        for (String[] c : cases) {
            int from = baos.size();
            enc.handle(HttpMessage.RESP(Integer.parseInt(c[0]), c[1]));
            String resp = new String(baos.toByteArray(), from, baos.size() - from, "US-ASCII");

            assertTrue("status line of " + c[0] + " in: " + resp, resp.startsWith("HTTP/1.1 " + c[0] + " "));
            int hdrEnd = resp.indexOf("\r\n\r\n");
            assertTrue("no blank line ending the headers in: " + resp, hdrEnd >= 0);

            Matcher m = CONTENT_LENGTH.matcher(resp.substring(0, hdrEnd + 2));
            assertTrue("no Content-Length in: " + resp, m.find());
            assertEquals(c[1], resp.substring(hdrEnd + 4));
            assertEquals(c[1].length(), Integer.parseInt(m.group(1)));
            assertTrue("no Connection: keep-alive in: " + resp, resp.contains("\r\nConnection: keep-alive\r\n"));
        }
    }

    @Test
    public void noBodyIsWrittenAfterA204Or304() throws Exception {
        for (int status : new int[] { 204, 304 }) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            new HttpEncoder(new HttpConfig(), "", baos).handle(HttpMessage.RESP(status, "hello"));
            String resp = new String(baos.toByteArray(), "US-ASCII");
            assertTrue(resp, resp.startsWith("HTTP/1.1 " + status + " "));
            assertTrue("a body after the blank line: " + resp, resp.endsWith("\r\n\r\n"));
        }
    }

    @Test
    public void missingReasonPhraseIsFilledFromStatus() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        new HttpEncoder(new HttpConfig(), "", baos).handle(HttpMessage.RESP(404, "Page not found."));
        assertTrue(new String(baos.toByteArray(), "US-ASCII").startsWith("HTTP/1.1 404 Not Found\r\n"));
    }

    @Test
    public void givenReasonPhraseIsKept() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        new HttpEncoder(new HttpConfig(), "", baos).handle(HttpMessage.RESP(200, "x").setStatusLine("Custom"));
        assertTrue(new String(baos.toByteArray(), "US-ASCII").startsWith("HTTP/1.1 200 Custom\r\n"));
    }

    private static String encoded(HttpMessage m, boolean keepAlive, boolean[] result) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        result[0] = new HttpEncoder(new HttpConfig(), "", baos).encode(m, keepAlive);
        return new String(baos.toByteArray(), "US-ASCII");
    }

    @Test
    public void encodeWithoutKeepAliveWritesConnectionClose() throws Exception {
        boolean[] open = new boolean[1];
        String resp = encoded(HttpMessage.RESP(200, "x"), false, open);
        assertTrue(resp, resp.contains("\r\nConnection: close\r\n"));
        assertFalse(resp, resp.contains("Keep-Alive:"));
        assertFalse(open[0]);
    }

    @Test
    public void encodeWithKeepAliveWritesKeepAlive() throws Exception {
        boolean[] open = new boolean[1];
        String resp = encoded(HttpMessage.RESP(200, "x"), true, open);
        assertTrue(resp, resp.contains("\r\nConnection: keep-alive\r\n"));
        assertTrue(open[0]);
    }

    @Test
    public void responseWithOwnConnectionCloseIsNotKeptAlive() throws Exception {
        boolean[] open = new boolean[1];
        String resp = encoded(HttpMessage.RESP(200, "x", "Connection", "close"), true, open);
        assertFalse(open[0]);
        assertEquals(resp, 1, resp.split("Connection: ", -1).length - 1);
    }
}
