package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpDecoder;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import org.junit.Test;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.*;

/**
 * The line limit of the decoder, which every line of a request or response goes through: request line, response
 * line, header lines and chunk size lines. A line of exactly the limit is read; one byte more is a client fault
 * (400, "too large"). Lengths exclude CR and LF.
 */
public class HttpLineLimitUnitTest {

    private static final int LIMIT = 200;

    /** A line of {@code len} bytes: the prefix, then 'a' padding. */
    private static String line(String prefix, int len) {
        StringBuilder sb = new StringBuilder(len).append(prefix);
        while (sb.length() < len) sb.append('a');
        return sb.toString();
    }

    private static HttpDecoder decoder(String text, int maxLine) {
        HttpConfig config = new HttpConfig();
        config.setMaxLineSize(maxLine);
        return new HttpDecoder(new ByteArrayInputStream(text.getBytes(java.nio.charset.Charset.forName("US-ASCII"))), config);
    }

    private static void assertTooLarge(HttpException e) {
        assertEquals(400, e.getStatus());
        assertEquals(HttpDecoder.TOO_LARGE_MSG, e.getStatusLine());
    }

    @Test
    public void responseLineOfMaxLineSizeIsRead() {
        HttpMessage m = decoder(line("HTTP/1.1 200 ", LIMIT) + "\r\n\r\n", LIMIT).decode(true);
        assertEquals(200, m.getStatus());
    }

    @Test
    public void responseLineOneByteOverMaxLineSizeIsTooLarge() {
        try {
            decoder(line("HTTP/1.1 200 ", LIMIT + 1) + "\r\n\r\n", LIMIT).decode(true);
            fail("response line over the limit was read");
        } catch (HttpException e) {
            assertTooLarge(e);
        }
    }

    @Test
    public void headerLineOfMaxLineSizeIsRead() {
        HttpMessage m = decoder("GET / HTTP/1.1\r\n" + line("X-Long: ", LIMIT) + "\r\n\r\n", LIMIT).decode(false);
        assertEquals("/", m.getUri());
    }

    @Test
    public void headerLineOneByteOverMaxLineSizeIsTooLarge() {
        try {
            decoder("GET / HTTP/1.1\r\n" + line("X-Long: ", LIMIT + 1) + "\r\n\r\n", LIMIT).decode(false);
            fail("header line over the limit was read");
        } catch (HttpException e) {
            assertTooLarge(e);
        }
    }

    @Test
    public void chunkSizeLineOfMaxLineSizeIsRead() {
        String text = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                + line("4;x=", LIMIT) + "\r\nabcd\r\n0\r\n\r\n";
        HttpMessage m = decoder(text, LIMIT).decode(true);
        assertEquals("abcd", new String(m.getBody(), java.nio.charset.Charset.forName("US-ASCII")));
    }

    @Test
    public void chunkSizeLineOneByteOverMaxLineSizeIsTooLarge() {
        String text = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                + line("4;x=", LIMIT + 1) + "\r\nabcd\r\n0\r\n\r\n";
        try {
            decoder(text, LIMIT).decode(true);
            fail("chunk size line over the limit was read");
        } catch (HttpException e) {
            assertTooLarge(e);
        }
    }

    /** The limit is enforced below the reader's initial buffer size of 128 bytes too. */
    @Test
    public void limitBelowInitialBufferSizeIsEnforced() {
        assertEquals(200, decoder(line("HTTP/1.1 200 ", 40) + "\r\n\r\n", 40).decode(true).getStatus());
        try {
            decoder(line("HTTP/1.1 200 ", 41) + "\r\n\r\n", 40).decode(true);
            fail("response line over a limit of 40 was read");
        } catch (HttpException e) {
            assertTooLarge(e);
        }
    }
}
