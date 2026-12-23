package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.PerfSample;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.integ.PrometheusPushOutput;
import com.jitlogic.zorka.core.integ.TcpTextOutput;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixTrapper;
import com.jitlogic.zorka.core.metrics.OtelSample;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.test.integ.PrometheusPushOutputUnitTest.*;

import static org.junit.Assert.*;

/** Run by {@link AsciiJvmOutputsUnitTest} in a JVM whose default charset is US-ASCII. */
public class AsciiJvmOutputChecks {

    private static final String TXT = "zażółć😀";

    @Before
    public void checkPlatformCharset() {
        assertEquals(StandardCharsets.US_ASCII, Charset.defaultCharset());
    }

    private static String base64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void testZabbixTrapperSendsHostItemAndValueAsBase64OfUtf8() {
        final List<String> sent = new ArrayList<String>();
        ZabbixTrapper trapper = new ZabbixTrapper("127.0.0.1", "host", "item") {
            @Override
            public boolean submit(String msg) {
                return sent.add(msg);
            }
        };

        trapper.send("h-" + TXT, "i-" + TXT, "v-" + TXT);

        assertEquals("<req><host>" + base64("h-" + TXT) + "</host><key>" + base64("i-" + TXT)
                + "</key><data>" + base64("v-" + TXT) + "</data></req>", sent.get(0));
    }

    /** What a push output makes of one counter sample whose label value is {@link #TXT}. */
    private static final byte[] SAMPLE_TEXT = ("# TYPE fixture_request_count_total counter\n"
            + "fixture_request_count_total{http_route=\"" + TXT + "\"} 1\n").getBytes(StandardCharsets.UTF_8);

    private static void pushSample(ZorkaSubmitter<PerfTextChunk> output) {
        SymbolRegistry symbols = new SymbolRegistry();
        Map<String, String> none = map();
        new PrometheusPushOutput(symbols, none, null, new PerfAttrFilter(symbols, null, null, null),
                new PerfSampleFilter(symbols, none, none), output)
                .submit(record(Arrays.<PerfSample>asList(
                        new OtelSample(HITS, attrs("http.route", TXT), null, null, 1L))));
    }

    @Test
    public void testPushOutputEncodesLabelValuesAsUtf8() {
        final List<PerfTextChunk> chunks = new ArrayList<PerfTextChunk>();

        pushSample(new ZorkaSubmitter<PerfTextChunk>() {
            @Override
            public boolean submit(PerfTextChunk chunk) {
                return chunks.add(chunk);
            }
        });

        assertArrayEquals(SAMPLE_TEXT, chunks.get(0).getData());
    }

    @Test
    public void testHttpTextEndpointServesUtf8() {
        HttpTextEndpoint endpoint = new HttpTextEndpoint("/metrics", 60000, "\n");
        endpoint.submit(new PerfTextChunk("metrics", ("x{a=\"" + TXT + "\"} 1\n").getBytes(StandardCharsets.UTF_8)));

        byte[] page = endpoint.handle(HttpMessage.GET("/metrics")).getBody();

        assertArrayEquals(("x{a=\"" + TXT + "\"} 1\n\n").getBytes(StandardCharsets.UTF_8), page);
    }

    @Test
    public void testTcpTextOutputSendsTheChunksOfAPushOutput() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            TcpTextOutput tcp = new TcpTextOutput("ascii-jvm-tcp", map("addr", "127.0.0.1:" + server.getLocalPort()));
            tcp.start();
            try {
                pushSample(tcp);
                assertArrayEquals(SAMPLE_TEXT, receive(server));
            } finally {
                tcp.stop();
            }
        }
    }

    /** @return what the next connection to the server sends until it closes */
    private static byte[] receive(ServerSocket server) throws Exception {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            InputStream is = socket.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[256];
            for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
                bytes.write(buf, 0, n);
            }
            return bytes.toByteArray();
        }
    }
}
