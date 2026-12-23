package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClosedException;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpDecoder;
import com.jitlogic.zorka.common.http.HttpException;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.UnsupportedEncodingException;

import static org.junit.Assert.*;

/** What {@link HttpDecoder} does with a stream that ends before the blank line after the headers. */
public class HttpHeadersCutUnitTest {

    private static final boolean REQUEST = false, RESPONSE = true;

    private HttpDecoder decoder(String input) throws UnsupportedEncodingException {
        return new HttpDecoder(new ByteArrayInputStream(input.getBytes("US-ASCII")), new HttpConfig());
    }

    private void assertRefused(HttpDecoder decoder, boolean isResponse, String input) {
        try {
            decoder.decode(isResponse);
            fail("accepted: " + input);
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(HttpDecoder.MALFORMED_MSG, e.getStatusLine());
        }
    }

    private void assertRefused(boolean isResponse, String... inputs) throws Exception {
        for (String input : inputs) {
            assertRefused(decoder(input), isResponse, input);
        }
    }

    private void assertClosed(HttpDecoder decoder) {
        try {
            decoder.decode(REQUEST);
            fail("no HttpClosedException");
        } catch (HttpClosedException e) {
            // expected
        }
    }

    @Test
    public void responseCutAfterTheFirstLineIsMalformed() throws Exception {
        assertRefused(RESPONSE, "HTTP/1.1 200 OK", "HTTP/1.1 200 OK\r\n");
    }

    @Test
    public void requestCutAfterTheFirstLineIsMalformed() throws Exception {
        assertRefused(REQUEST, "GET /p HTTP/1.1", "GET /p HTTP/1.1\r\n");
    }

    @Test
    public void responseCutAfterAHeaderLineIsMalformed() throws Exception {
        assertRefused(RESPONSE,
                "HTTP/1.1 200 OK\r\nX-A: 1",
                "HTTP/1.1 200 OK\r\nX-A: 1\r\n",
                "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n",
                "HTTP/1.1 204 No Content\r\nX-A: 1\r\n");
    }

    @Test
    public void requestCutAfterAHeaderLineIsMalformed() throws Exception {
        assertRefused(REQUEST, "GET /p HTTP/1.1\r\nX-A: 1", "GET /p HTTP/1.1\r\nX-A: 1\r\n");
    }

    @Test
    public void messageCutBetweenTheCrAndLfOfTheBlankLineIsMalformed() throws Exception {
        assertRefused(RESPONSE, "HTTP/1.1 200 OK\r\n\r", "HTTP/1.1 200 OK\r\nX-A: 1\r\n\r");
        assertRefused(REQUEST, "GET /p HTTP/1.1\r\n\r", "GET /p HTTP/1.1\r\nX-A: 1\r\n\r");
    }

    @Test
    public void emptyStreamIsAClosedConnectionForARequest() throws Exception {
        assertClosed(decoder(""));

        HttpDecoder keptAlive = decoder("GET /p HTTP/1.1\r\n\r\n");
        assertEquals("/p", keptAlive.decode(REQUEST).getUri());
        assertClosed(keptAlive);
    }

    @Test
    public void emptyStreamIsMalformedForAResponse() throws Exception {
        assertRefused(RESPONSE, "");
    }

    @Test
    public void streamEndingInsideTheTrailerIsAccepted() throws Exception {
        String head = "POST /p HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n";
        assertEquals("hello", decoder(head + "X-T: 1").decode(REQUEST).getBodyAsString());
        assertEquals("hello", decoder(head + "X-T: 1\r\n").decode(REQUEST).getBodyAsString());
    }
}
