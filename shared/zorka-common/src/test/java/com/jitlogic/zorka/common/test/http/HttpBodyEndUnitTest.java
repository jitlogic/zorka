package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpDecoder;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpMethod;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UnsupportedEncodingException;
import java.util.Collections;

import static org.junit.Assert.*;

/** Where {@link HttpDecoder} takes the body of a message to end. */
public class HttpBodyEndUnitTest {

    private static final String CHUNKED_HEAD = "POST /p HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n";

    private final HttpConfig config = new HttpConfig();

    private HttpDecoder decoder(String input) throws UnsupportedEncodingException {
        InputStream is = new ByteArrayInputStream(input.getBytes("US-ASCII"));
        return new HttpDecoder(is, config);
    }

    private void assertRefused(String input, String statusLine) throws Exception {
        try {
            decoder(input).decode(false);
            fail("accepted: " + input);
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(statusLine, e.getStatusLine());
        }
    }

    @Test
    public void trailerIsReadAndNotAddedToTheHeaders() throws Exception {
        HttpDecoder decoder = decoder(CHUNKED_HEAD + "5\r\nhello\r\n0\r\nX-Checksum: 1234\r\nX-Other: a,b\r\n\r\n"
                + "GET /next HTTP/1.1\r\n\r\n");

        HttpMessage first = decoder.decode(false);
        assertEquals("hello", first.getBodyAsString());
        assertEquals(1, first.getHeaders().size());

        assertEquals("/next", decoder.decode(false).getUri());
    }

    @Test
    public void streamEndingAfterTheLastChunkSizeLineIsAccepted() throws Exception {
        assertEquals("hello", decoder(CHUNKED_HEAD + "5\r\nhello\r\n0\r\n").decode(false).getBodyAsString());
        assertEquals("hello", decoder(CHUNKED_HEAD + "5\r\nhello\r\n0").decode(false).getBodyAsString());
    }

    /** CHUNKED_HEAD has one header line of 28 bytes, CR LF included; "T: " + 20 characters + CR LF is 25. */
    private static final String TRAILER_LINE = "T: aaaaaaaaaaaaaaaaaaaa\r\n";

    @Test
    public void headerAndTrailerOfExactlyMaxHeadersSizeAreRead() throws Exception {
        config.setMaxHeadersSize(28 + 2 * 25);
        String message = CHUNKED_HEAD + "0\r\n" + TRAILER_LINE + TRAILER_LINE + "\r\n";
        HttpDecoder decoder = decoder(message + message);
        assertEquals("/p", decoder.decode(false).getUri());
        assertEquals("/p", decoder.decode(false).getUri());
    }

    @Test
    public void trailerCountsAgainstMaxHeadersSizeWithTheHeaders() throws Exception {
        config.setMaxHeadersSize(28 + 2 * 25 - 1);
        assertRefused(CHUNKED_HEAD + "0\r\n" + TRAILER_LINE + TRAILER_LINE + "\r\n", HttpDecoder.TOO_LARGE_MSG);
    }

    @Test
    public void trailerFieldWithAnEmptyValueIsRead() throws Exception {
        HttpDecoder decoder = decoder(CHUNKED_HEAD + "5\r\nhello\r\n0\r\nX-E:\r\nX-F: \r\n\r\n"
                + "GET /next HTTP/1.1\r\n\r\n");

        assertEquals("hello", decoder.decode(false).getBodyAsString());
        assertEquals("/next", decoder.decode(false).getUri());
    }

    @Test
    public void bodyCutShortIsMalformed() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: 50\r\n\r\nfour", HttpDecoder.MALFORMED_MSG);
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: 50\r\n\r\n", HttpDecoder.MALFORMED_MSG);
        assertRefused(CHUNKED_HEAD + "5\r\nhel", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void bodyOfExactlyItsContentLengthIsRead() throws Exception {
        HttpMessage msg = decoder("POST /p HTTP/1.1\r\nContent-Length: 4\r\n\r\nfour").decode(false);
        assertEquals("four", msg.getBodyAsString());
    }

    @Test
    public void chunkDataNotFollowedByAnEmptyLineIsMalformed() throws Exception {
        assertRefused(CHUNKED_HEAD + "5\r\nhelloXX\r\n0\r\n\r\n", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void signedChunkSizeIsMalformed() throws Exception {
        assertRefused(CHUNKED_HEAD + "-1\r\n", HttpDecoder.MALFORMED_MSG);
        assertRefused(CHUNKED_HEAD + "+5\r\nhello\r\n0\r\n\r\n", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void chunkSizeWithAnExtensionIsRead() throws Exception {
        HttpMessage msg = decoder(CHUNKED_HEAD + "5;ext=1\r\nhello\r\n0;last\r\n\r\n").decode(false);
        assertEquals("hello", msg.getBodyAsString());
    }

    @Test
    public void signedContentLengthIsMalformed() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: -4\r\n\r\nfour", HttpDecoder.MALFORMED_MSG);
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: +4\r\n\r\nfour", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void whitespaceAfterAHeaderValueDoesNotHideTheBody() throws Exception {
        assertEquals("four", decoder("POST /p HTTP/1.1\r\nContent-Length: 4 \t\r\n\r\nfour").decode(false)
                .getBodyAsString());
        assertEquals("four", decoder("POST /p HTTP/1.1\r\nTransfer-Encoding: chunked \r\n\r\n4\r\nfour\r\n0\r\n\r\n")
                .decode(false).getBodyAsString());
    }

    @Test
    public void informationalNoContentAndNotModifiedResponsesHaveNoBodyWhateverTheirHeadersSay() throws Exception {
        HttpDecoder decoder = decoder("HTTP/1.1 100 Continue\r\nContent-Length: 4\r\n\r\n"
                + "HTTP/1.1 204 No Content\r\nTransfer-Encoding: chunked\r\n\r\n"
                + "HTTP/1.1 304 Not Modified\r\nContent-Length: 4\r\n\r\n"
                + "HTTP/1.1 304 Not Modified\r\nTransfer-Encoding: chunked\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfour");
        for (int status : new int[] {100, 204, 304, 304}) {
            HttpMessage msg = decoder.decode(true);
            assertEquals(status, msg.getStatus());
            assertNull(msg.getBody());
        }
        assertEquals("four", decoder.decode(true).getBodyAsString());
    }

    @Test
    public void differentContentLengthsAreMalformed() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 3\r\n\r\nabc", HttpDecoder.MALFORMED_MSG);
        assertRefused("POST /p HTTP/1.1\r\nContent-Length: 1\r\ncontent-length: 3\r\n\r\nabc", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void theSameContentLengthTwiceIsRead() throws Exception {
        assertEquals("abc", decoder("POST /p HTTP/1.1\r\nContent-Length: 3\r\nContent-Length: 3\r\n\r\nabc").decode(false)
                .getBodyAsString());
    }

    @Test
    public void responseWithNeitherLengthNorTransferEncodingHasTheBytesUpToTheEndOfTheStreamAsItsBody() throws Exception {
        HttpDecoder decoder = decoder("HTTP/1.1 200 OK\r\nX-A: 1\r\n\r\nhello\r\nworld");
        assertEquals("hello\r\nworld", decoder.decode(true).getBodyAsString());
        assertTrue(decoder.isStreamEnded());
    }

    @Test
    public void emptyBodyUpToTheEndOfTheStreamIsNoBody() throws Exception {
        HttpDecoder decoder = decoder("HTTP/1.1 200 OK\r\n\r\n");
        assertNull(decoder.decode(true).getBody());
        assertTrue(decoder.isStreamEnded());
    }

    @Test
    public void responseWithAnEmptyTransferEncodingHasTheBytesUpToTheEndOfTheStreamAsItsBody() throws Exception {
        HttpDecoder decoder = decoder("HTTP/1.1 200 OK\r\nTransfer-Encoding:\r\n\r\nbody");
        assertEquals("body", decoder.decode(true).getBodyAsString());
        assertTrue(decoder.isStreamEnded());
    }

    @Test
    public void responseWithATransferEncodingThatNamesNoCodingHasTheBytesUpToTheEndOfTheStreamAsItsBody() throws Exception {
        HttpDecoder decoder = decoder("HTTP/1.1 200 OK\r\nTransfer-Encoding: ,\r\n\r\nbody");
        assertEquals("body", decoder.decode(true).getBodyAsString());
        assertTrue(decoder.isStreamEnded());
    }

    @Test
    public void emptyTransferEncodingWithContentLengthHasTheLengthAsItsBody() throws Exception {
        assertEquals("four", decoder("POST /p HTTP/1.1\r\nTransfer-Encoding:\r\nContent-Length: 4\r\n\r\nfour")
                .decode(false).getBodyAsString());
        assertEquals("four", decoder("HTTP/1.1 200 OK\r\nTransfer-Encoding:\r\nContent-Length: 4\r\n\r\nfour")
                .decode(true).getBodyAsString());
    }

    @Test
    public void requestWithATransferEncodingThatNamesNoCodingHasNoBody() throws Exception {
        assertNoBodyAndStreamNotEnded("POST /p HTTP/1.1\r\nTransfer-Encoding:\r\n\r\n", false);
        assertNoBodyAndStreamNotEnded("POST /p HTTP/1.1\r\nTransfer-Encoding: ,\r\n\r\n", false);
    }

    @Test
    public void bodyUpToTheEndOfTheStreamIsLimitedToMaxBodySize() throws Exception {
        config.setMaxBodySize(10000); // more than one read of the decoder
        String head = "HTTP/1.1 200 OK\r\n\r\n";
        String body = String.join("", Collections.nCopies(1000, "0123456789"));
        assertEquals(body, decoder(head + body).decode(true).getBodyAsString());
        try {
            decoder(head + body + "x").decode(true);
            fail("body over the limit was read");
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(HttpDecoder.TOO_LARGE_MSG, e.getStatusLine());
        }
    }

    /** A decoder whose stream stays open after the input: reading past it fails the test. */
    private HttpDecoder decoderOnAnOpenStream(String input) throws UnsupportedEncodingException {
        InputStream open = new InputStream() {
            @Override
            public int read() {
                throw new AssertionError("read past the end of the message");
            }
        };
        InputStream head = new ByteArrayInputStream(input.getBytes("US-ASCII"));
        return new HttpDecoder(new SequenceInputStream(head, open), config);
    }

    private void assertNoBodyAndStreamNotEnded(String input, boolean isResponse) throws Exception {
        HttpDecoder decoder = decoderOnAnOpenStream(input);
        assertNull(decoder.decode(isResponse).getBody());
        assertFalse(decoder.isStreamEnded());
    }

    @Test
    public void messagesWithoutABodyDoNotWaitForTheEndOfTheStream() throws Exception {
        assertNoBodyAndStreamNotEnded("POST /p HTTP/1.1\r\n\r\n", false);
        assertNoBodyAndStreamNotEnded("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n", true);
        assertNoBodyAndStreamNotEnded("HTTP/1.1 204 No Content\r\n\r\n", true);
    }

    private void assertResponseRefused(String input, String statusLine) throws Exception {
        try {
            decoder(input).decode(true);
            fail("accepted: " + input);
        } catch (HttpException e) {
            assertEquals(400, e.getStatus());
            assertEquals(statusLine, e.getStatusLine());
        }
    }

    @Test
    public void transferCodingBeforeChunkedIsRefused() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nTransfer-Encoding: gzip, chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
                HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void transferCodingAloneIsRefused() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nTransfer-Encoding: gzip\r\n\r\nhello", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void transferCodingsOverSeveralHeaderLinesAreRefused() throws Exception {
        assertRefused("POST /p HTTP/1.1\r\nTransfer-Encoding: gzip\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
                HttpDecoder.MALFORMED_MSG);
        assertRefused("POST /p HTTP/1.1\r\nTransfer-Encoding: chunked\r\nTransfer-Encoding: gzip\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
                HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void transferCodingInAResponseIsRefused() throws Exception {
        assertResponseRefused("HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip, chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
                HttpDecoder.MALFORMED_MSG);
        assertResponseRefused("HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip\r\n\r\nhello", HttpDecoder.MALFORMED_MSG);
    }

    @Test
    public void chunkedInAnyCaseAndAfterAnEmptyListElementIsRead() throws Exception {
        assertEquals("hello", decoder("POST /p HTTP/1.1\r\nTransfer-Encoding: Chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n")
                .decode(false).getBodyAsString());
        assertEquals("hello", decoder("POST /p HTTP/1.1\r\nTransfer-Encoding: , chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n")
                .decode(false).getBodyAsString());
    }

    @Test
    public void answersWithoutABodyAreReadWhateverTheirTransferCoding() throws Exception {
        HttpDecoder notModified = decoder("HTTP/1.1 304 Not Modified\r\nTransfer-Encoding: gzip, chunked\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfour");
        assertNull(notModified.decode(true).getBody());
        assertEquals("four", notModified.decode(true).getBodyAsString());

        HttpDecoder head = decoder("HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip, chunked\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfour");
        assertNull(head.decodeResponse(HttpMethod.HEAD).getBody());
        assertEquals("four", head.decode(true).getBodyAsString());
    }
}
