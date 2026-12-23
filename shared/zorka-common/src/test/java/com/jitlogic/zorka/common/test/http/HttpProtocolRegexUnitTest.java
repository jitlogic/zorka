package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import org.junit.Test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

import static com.jitlogic.zorka.common.http.HttpProtocol.*;

public class HttpProtocolRegexUnitTest {

    public void are(Pattern re, String s, String...gs) {
        Matcher m = re.matcher(s);

        assertTrue("Doesn't match: s='" + s + "' re='" + re + "'", m.matches());
        int ngroups = m.groupCount();
        assertTrue("Missing groups: s='" + s + "' re='" + re + "'", ngroups <= gs.length+1);

        for (int i = 0; i < gs.length; i++) {
            assertEquals("Group " + i + " s='" + s + "', re='" + re + "'", gs[i], m.group(i+1));
        }
    }

    @Test
    public void testUrlMatcher() {
        are(RE_URL,"http://127.0.0.1:19005", "http", "127.0.0.1", ":19005", null);
        are(RE_URL,"http://localhost", "http", "localhost", null, null);
        are(RE_URL,"https://foobar.com/blah", "https", "foobar.com", null, "/blah");
        are(RE_URL,"https://foobar.com/blah?foo=bar", "https", "foobar.com", null, "/blah", "?foo=bar");
    }

    @Test
    public void testReqMatcher() {
        are(RE_REQ_LINE, "GET / HTTP/1.1", "GET", "/", null, "HTTP/1.1");
        are(RE_REQ_LINE, "GET /css/zico.css HTTP/1.1", "GET", "/css/zico.css", null, "HTTP/1.1");
        are(RE_REQ_LINE, "GET /view/mon/trace/list?text=SQL%20bromba HTTP/1.1", "GET", "/view/mon/trace/list",
                "?text=SQL%20bromba", "HTTP/1.1");
    }

    private static final String[] QUERIES_RFC = {
            "?db=my.db", "?match[]=a:b", "?m=a+b", "?m=a,b", "?t=@x", "?t=(a)", "?t=a?b",
            "?Az09-._~!$&'()*+,;=:@/?%2B",
    };

    private static final String[] PATHS_RFC = {
            "/a+b", "/a@b", "/a,b", "/a;v=1",
            "/Az09-._~!$&'()*+,;=:@/%2B",
    };

    /** Characters that were accepted before the fix and must stay accepted. */
    private static final String[] KEPT_QUERIES = { "?a=`[]%", "?b=%zz" };
    private static final String[] KEPT_PATHS = { "/a`#^" };

    /** Characters refused before the fix and after it: a refused character in the middle of the text. */
    private static final String[] REFUSED_CHARS = { " ", "\t", "\u0001", "\u007f", "\u00e9", "\u017c" };

    private void urlAndReqLine(String path, String query) {
        String q = query.isEmpty() ? null : query;
        are(RE_URL, "http://127.0.0.1:8086" + path + query, "http", "127.0.0.1", ":8086", path, q);
        are(RE_REQ_LINE, "GET " + path + query + " HTTP/1.1", "GET", path, q, "HTTP/1.1");
    }

    private void refused(String s) {
        assertFalse("Matches URL: '" + s + "'", RE_URL.matcher("http://127.0.0.1:8086" + s).matches());
        assertFalse("Matches request line: '" + s + "'", RE_REQ_LINE.matcher("GET " + s + " HTTP/1.1").matches());
    }

    @Test
    public void testQueryCharactersAllowedByRfc3986() {
        for (String q : QUERIES_RFC) {
            urlAndReqLine("/write", q);
        }
    }

    @Test
    public void testPathCharactersAllowedByRfc3986() {
        for (String p : PATHS_RFC) {
            urlAndReqLine(p, "");
            urlAndReqLine(p, "?x=1");
        }
    }

    @Test
    public void testQueryEndsPathAndCapturesGroups() {
        urlAndReqLine("/a", "?b=c?d/e");
    }

    @Test
    public void testCharactersAcceptedBeforeStillAccepted() {
        for (String q : KEPT_QUERIES) {
            urlAndReqLine("/write", q);
        }
        for (String p : KEPT_PATHS) {
            urlAndReqLine(p, "");
            urlAndReqLine(p, "?x=1");
        }
    }

    @Test
    public void testSpaceControlAndNonAsciiRefusedInPathAndQuery() {
        for (String c : REFUSED_CHARS) {
            refused("/a" + c + "b");
            refused("/write?x=a" + c + "b");
        }
        refused("/a[b");
        refused("/a%zzb");
    }

    /** A path of exactly {@code length} characters, built from whole {@code unit}s and padded with 'a'. */
    private static String pathOf(String unit, int length) {
        StringBuilder sb = new StringBuilder("/");
        while (sb.length() + unit.length() <= length) sb.append(unit);
        while (sb.length() < length) sb.append('a');
        return sb.toString();
    }

    @Test
    public void testPathOfMaxLineSizeMatchedPlainAndAlternating() {
        int n = HttpConfig.MAX_LINE_SIZE;
        urlAndReqLine(pathOf("a", n), "");
        urlAndReqLine(pathOf("a", n), "?x=1");
        urlAndReqLine(pathOf("a%41", n), "");
        urlAndReqLine(pathOf("a%41", n), "?x=1");
    }

    @Test
    public void testPathOfMaxLineSizeWithBarePercentRefused() {
        int n = HttpConfig.MAX_LINE_SIZE;
        refused(pathOf("a", n) + "%/a");
        refused(pathOf("a%41", n) + "%/a");
    }

}