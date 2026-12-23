package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpDecoder;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.UnsupportedEncodingException;
import java.util.Collections;

import static org.junit.Assert.*;

/** How {@link HttpDecoder} reads a header line: a field value may be empty; a line without a name and a colon is refused. */
public class HttpHeaderLineUnitTest {

    private final HttpConfig config = new HttpConfig();

    private HttpDecoder decoder(String input) throws UnsupportedEncodingException {
        return new HttpDecoder(new ByteArrayInputStream(input.getBytes("UTF-8")), config);
    }

    private void assertRefused(String input) throws Exception {
        try {
            decoder(input).decode(false);
            fail("accepted: " + input);
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(HttpDecoder.MALFORMED_MSG, e.getStatusLine());
        }
    }

    @Test
    public void requestHeaderWithAnEmptyOrBlankValueIsReadAsAnEmptyString() throws Exception {
        HttpMessage msg = decoder("GET / HTTP/1.1\r\nX-E:\r\nX-F: \r\nX-G: v\r\n\r\n").decode(false);
        assertEquals("", msg.getHeader("X-E"));
        assertEquals("", msg.getHeader("X-F"));
        assertEquals("v", msg.getHeader("X-G"));
    }

    @Test
    public void responseHeaderWithAnEmptyOrBlankValueIsReadAsAnEmptyString() throws Exception {
        HttpMessage msg = decoder("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nX-E:\r\nX-F: \r\nX-G: v\r\n\r\n").decode(true);
        assertEquals("", msg.getHeader("X-E"));
        assertEquals("", msg.getHeader("X-F"));
        assertEquals("v", msg.getHeader("X-G"));
    }

    @Test
    public void headerLineWithoutAColonOrWithoutAName() throws Exception {
        assertRefused("GET / HTTP/1.1\r\nX-E\r\n\r\n");
        assertRefused("GET / HTTP/1.1\r\nX-E a\r\n\r\n");
        assertRefused("GET / HTTP/1.1\r\nX E:\r\n\r\n");
        assertRefused("GET / HTTP/1.1\r\n: a\r\n\r\n");
        assertRefused("GET / HTTP/1.1\r\n :\r\n\r\n");
        assertRefused("GET / HTTP/1.1\r\n:\r\n\r\n");
    }

    @Test
    public void emptyContentLengthOfARequestIsRefused() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nContent-Length:\r\n\r\n");
    }

    @Test(timeout = 10000)
    public void headerValueOfSpacesAndALineTerminatorInsideIsRefusedQuickly() throws Exception {
        String spaces = String.join("", Collections.nCopies(31000, " "));
        assertRefused("GET / HTTP/1.1\r\nX:" + spaces + "a\u0085b\r\n\r\n");
    }
}
