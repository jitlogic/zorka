package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpDecoder;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;

import static org.junit.Assert.*;

/** The limits of {@link HttpDecoder} on the total size of one message. */
public class HttpSizeLimitUnitTest {

    private static final String CHUNKED_HEAD = "POST /p HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n";

    private final HttpConfig config = new HttpConfig();

    private HttpDecoder decoder(String input) throws UnsupportedEncodingException {
        InputStream is = new ByteArrayInputStream(input.getBytes("US-ASCII"));
        return new HttpDecoder(is, config);
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    /** A chunk of the given length, filled with one character. */
    private static String chunk(char c, int length) {
        return Integer.toHexString(length) + "\r\n" + repeat(c, length) + "\r\n";
    }

    private void assertRefused(String input, String statusLine) throws Exception {
        try {
            decoder(input).decode(false);
            fail("accepted");
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(statusLine, e.getStatusLine());
        }
    }

    private void assertTooLarge(String input) throws Exception {
        assertRefused(input, HttpDecoder.TOO_LARGE_MSG);
    }

    @Test
    public void chunksAddingUpToMoreThanMaxBodySizeAreRefused() throws Exception {
        config.setMaxBodySize(100);
        StringBuilder req = new StringBuilder(CHUNKED_HEAD);
        for (int i = 0; i < 10; i++) req.append(chunk('a', 80));
        assertTooLarge(req.append("0\r\n\r\n").toString());
        assertTooLarge(CHUNKED_HEAD + chunk('a', 60) + chunk('b', 41) + "0\r\n\r\n");
    }

    @Test
    public void chunkedBodyOfExactlyMaxBodySizeIsRead() throws Exception {
        config.setMaxBodySize(100);
        HttpMessage msg = decoder(CHUNKED_HEAD + chunk('a', 60) + chunk('b', 40) + "0\r\n\r\n").decode(false);
        assertEquals(repeat('a', 60) + repeat('b', 40), new String(msg.getBody(), "US-ASCII"));
    }

    @Test
    public void singleChunkOverMaxBodySizeIsRefused() throws Exception {
        config.setMaxBodySize(100);
        assertTooLarge(CHUNKED_HEAD + chunk('a', 160) + "0\r\n\r\n");
    }

    @Test
    public void chunkSizeThatWouldOverflowTheTotalIsRefused() throws Exception {
        config.setMaxBodySize(100);
        assertTooLarge(CHUNKED_HEAD + chunk('a', 4) + "7fffffff\r\n");
    }

    /** Copying the body read so far for every chunk would take minutes here. */
    @Test(timeout = 15000)
    public void bodyOfAMillionOneByteChunksIsReadQuickly() throws Exception {
        String chunk = chunk('a', 1);
        StringBuilder req = new StringBuilder(CHUNKED_HEAD);
        for (int i = 0; i < 1000000; i++) req.append(chunk);
        assertEquals(1000000, decoder(req.append("0\r\n\r\n").toString()).decode(false).getBody().length);
    }

    @Test
    public void chunkSizeThatIsNotHexadecimalIsMalformed() throws Exception {
        assertRefused(CHUNKED_HEAD + "zz\r\n", HttpDecoder.MALFORMED_MSG);
    }

    /** A request whose header lines, CR LF included, add up to the given number of bytes (at least 100). */
    private static String requestWithHeadersOf(int size) {
        // Two lines: "A: " + 45 + CR LF is 50 bytes, "B: " + value + CR LF is the rest.
        return "GET /p HTTP/1.1\r\nA: " + repeat('a', 45) + "\r\nB: " + repeat('b', size - 55) + "\r\n\r\n";
    }

    @Test
    public void headersOfExactlyMaxHeadersSizeAreRead() throws Exception {
        config.setMaxHeadersSize(200);
        assertEquals(2, decoder(requestWithHeadersOf(200)).decode(false).getHeaders().size());
    }

    @Test
    public void headersOverMaxHeadersSizeAreRefused() throws Exception {
        config.setMaxHeadersSize(200);
        assertTooLarge(requestWithHeadersOf(201));
    }

    @Test
    public void headerLimitHoldsForEachMessageOfAConnection() throws Exception {
        config.setMaxHeadersSize(200);
        HttpDecoder decoder = decoder(requestWithHeadersOf(150) + requestWithHeadersOf(150));
        assertEquals(2, decoder.decode(false).getHeaders().size());
        assertEquals(2, decoder.decode(false).getHeaders().size());
    }

    /** A response without a body may name the size of the full document (RFC 9110, 8.6): that size is not read. */
    @Test
    public void contentLengthOfAResponseWithoutABodyIsNotLimited() throws Exception {
        config.setMaxBodySize(100);
        HttpDecoder decoder = decoder(
                "HTTP/1.1 304 Not Modified\r\nContent-Length: 101\r\n\r\n" +
                "HTTP/1.1 304 Not Modified\r\nContent-Length: 3000000000\r\n\r\n" +
                "HTTP/1.1 204 No Content\r\nContent-Length: 101\r\n\r\n" +
                "HTTP/1.1 100 Continue\r\nContent-Length: 101\r\n\r\n" +
                "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfour");
        for (int status : new int[]{304, 304, 204, 100}) {
            HttpMessage msg = decoder.decode(true);
            assertEquals(status, msg.getStatus());
            assertNull(msg.getBody());
        }
        HttpMessage last = decoder.decode(true);
        assertEquals(200, last.getStatus());
        assertEquals("four", new String(last.getBody(), "US-ASCII"));
    }

    @Test
    public void requestWithContentLengthOverMaxBodySizeIsRefused() throws Exception {
        config.setMaxBodySize(100);
        assertTooLarge("POST /p HTTP/1.1\r\nContent-Length: 101\r\n\r\n");
    }

    @Test
    public void responseWithABodyOverMaxBodySizeIsRefused() throws Exception {
        config.setMaxBodySize(100);
        try {
            decoder("HTTP/1.1 200 OK\r\nContent-Length: 101\r\n\r\n").decode(true);
            fail("accepted");
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(HttpDecoder.TOO_LARGE_MSG, e.getStatusLine());
        }
    }
}
