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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.mail;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.mail.fake.FakeMessage;
import com.jitlogic.zorka.instrument.mail.fake.FakeSender;
import com.jitlogic.zorka.instrument.mail.fake.FakeSession;
import com.jitlogic.zorka.instrument.mail.fake.FakeTransport;
import com.jitlogic.zorka.instrument.mail.fake.FakeUrlName;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.springframework.mail.MailSendException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Module {@code mail}: each Probe on fakes, the guard {@code mail.send}, privacy and {@code mail.instrument}. */
public class MailModuleUnitTest {

    private static final String COUNT = "mail_client_operation_duration_seconds_count";

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture fixture;

    @After
    public void tearDown() throws Exception {
        if (fixture != null) {
            fixture.close();
        }
        scrape.close();
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder()
            .tracer(true).dtrace(true).modules("metrics", "mail"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        scrape.attach(fixture);
    }

    /** ENTER, then RETURN or (with a thrown exception) ERROR, then SUBMIT. */
    private void run(String sdef, Throwable error, Object... fields) {
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < fields.length; i += 2) {
            rec.put((String) fields[i], fields[i + 1]);
        }
        rec.put("T", 2000000L);
        if (error != null) {
            rec.put("ERR", error);
        }
        fixture.run(sdef, rec, Spy.ON_ENTER, error != null ? Spy.ON_ERROR : Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    private static Properties props(String... pairs) {
        Properties p = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private static FakeMessage message(String... pairs) {
        return new FakeMessage(new FakeSession(props(pairs)));
    }

    private static FakeSender sender(String host, int port) {
        return new FakeSender(host, port, null, new Properties(), null);
    }

    private List<String> metrics() {
        scrape.cycle();
        return scrape.scrape();
    }

    private void assertServer(String address, int port) {
        assertEquals("mail", fixture.traceType());
        assertEquals(address, fixture.traceAttrs().get("server.address"));
        assertEquals(port, fixture.traceAttrs().get("server.port"));
    }

    @Test
    public void aSpringSendIsOneSpanWithServerAndMessageCount() {
        start();
        run("MAIL_SPRING_SEND", null, "SENDER", sender("smtp.test", 2525),
            "MSG", new Object[]{message(), message(), message()});

        assertServer("smtp.test", 2525);
        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("send", a.get("mail.operation"));
        assertEquals(3, a.get("mail.message.count"));
        assertEquals("CLIENT", a.get("span.kind"));
        assertNull(a.get("error.type"));
        assertEquals(1L, fixture.zabbix("mail.client.calls[smtp.test]"));
        assertEquals(0L, fixture.zabbix("mail.client.errors[smtp.test]"));
        assertEquals(1.0, GaugeScrape.sample(metrics(), COUNT, "server_address=\"smtp.test\""), 0);
    }

    @Test
    public void aSingleMessageCountsAsOne() {
        start();
        run("MAIL_SPRING_SEND", null, "SENDER", sender("smtp.test", 25), "MSG", message());
        assertEquals(1, fixture.traceAttrs().get("mail.message.count"));
        run("MAIL_SPRING_SEND", null, "SENDER", sender("smtp.test", 25), "MSG", null);
        assertEquals(1, fixture.traceAttrs().get("mail.message.count"));
    }

    @Test
    public void theSessionAlreadyCreatedIsReadWithoutCreatingOne() {
        start();
        FakeSender sender = new FakeSender(null, -1, null, props("mail.smtp.host", "unused"),
            new FakeSession(props("mail.smtp.host", "s", "mail.smtp.port", "3025")));
        run("MAIL_SPRING_SEND", null, "SENDER", sender, "MSG", message());

        assertServer("s", 3025);
        assertEquals(0, sender.sessionCalls());
    }

    @Test
    public void withoutASessionTheJavaMailPropertiesAreRead() {
        start();
        FakeSender sender = new FakeSender(null, -1, null, props("mail.smtp.host", "j", "mail.smtp.port", "26"), null);
        run("MAIL_SPRING_SEND", null, "SENDER", sender, "MSG", message());

        assertServer("j", 26);
        assertEquals(0, sender.sessionCalls());
    }

    @Test
    public void aSenderWithoutAProtocolUsesTheTransportProtocolOfItsProperties() {
        start();
        FakeSession session = new FakeSession(
            props("mail.transport.protocol", "smtps", "mail.smtps.host", "mail.example.org"));
        run("MAIL_SPRING_SEND", null, "SENDER", new FakeSender(null, -1, null, new Properties(), session),
            "MSG", message());
        assertServer("mail.example.org", 465);

        run("MAIL_SPRING_SEND", null, "SENDER", new FakeSender("h", -1, "smtp", new Properties(), session),
            "MSG", message());
        assertServer("h", 25);
    }

    @Test
    public void aFailedSendIsAnErrorWithTheExceptionClass() {
        start();
        NestedCalls calls = new NestedCalls(fixture);
        assertThrows(MailSendException.class, () -> calls.call("MAIL_SPRING_SEND", "a.Sender", "send",
            new Object[]{sender("smtp.test", 25), message()}, () -> {
                throw new MailSendException("Mail server connection failed");
            }));

        String type = "org.springframework.mail.MailSendException";
        assertEquals(calls.spans().toString(), 1, calls.spans().size());
        NestedCalls.Span span = calls.spans().get(0);
        assertEquals("mail", span.type);
        assertTrue(span.toString(), span.error);
        assertEquals(type, span.attrs.get("error.type"));
        assertEquals(1L, fixture.zabbix("mail.client.errors[smtp.test]"));
        assertEquals(1.0, GaugeScrape.sample(metrics(), COUNT, "server_address=\"smtp.test\"",
            "error_type=\"" + type + "\""), 0);
    }

    @Test
    public void aStaticSendGoesToTheServerOfTheMessageSession() {
        start();
        run("MAIL_TRANSPORT_SEND", null, "MSG", message("mail.smtp.host", "t", "mail.smtp.port", "1025"));

        assertServer("t", 1025);
        assertEquals(1, fixture.traceAttrs().get("mail.message.count"));
        assertEquals(1L, fixture.zabbix("mail.client.calls[t]"));
    }

    @Test
    public void aStaticSendUsesTheProtocolOfTheMessageSession() {
        start();
        run("MAIL_TRANSPORT_SEND", null, "MSG",
            message("mail.transport.protocol.rfc822", "smtps", "mail.smtps.host", "tls"));
        assertServer("tls", 465);
    }

    @Test
    public void aStaticSendOfAMessageWithoutSessionReadsTheSystemProperties() {
        start();
        String old = System.setProperty("mail.smtp.host", "sys");
        try {
            run("MAIL_TRANSPORT_SEND", null, "MSG", new FakeMessage(null));
        } finally {
            if (old != null) {
                System.setProperty("mail.smtp.host", old);
            } else {
                System.clearProperty("mail.smtp.host");
            }
        }
        assertEquals("sys", fixture.traceAttrs().get("server.address"));
    }

    @Test
    public void sendMessageReadsTheUrlNameAndTheSessionOfTheTransport() {
        start();
        FakeUrlName url = new FakeUrlName("smtp", "u", -1);
        run("MAIL_TRANSPORT_SEND_MESSAGE", null,
            "TRANSPORT", new FakeTransport(url, new FakeSession(props("mail.smtp.port", "2025"))));

        assertServer("u", 2025);
        assertEquals(1, fixture.traceAttrs().get("mail.message.count"));
        assertEquals(1L, fixture.zabbix("mail.client.calls[u]"));
        assertEquals(0, url.userCalls());
    }

    @Test
    public void sendMessageUsesTheProtocolOfTheUrlName() {
        start();
        run("MAIL_TRANSPORT_SEND_MESSAGE", null,
            "TRANSPORT", new FakeTransport(new FakeUrlName("smtps", "u", -1), new FakeSession(props())));

        assertServer("u", 465);
    }

    @Test
    public void aSenderWithoutTheGettersHasNoServer() {
        start();
        run("MAIL_SPRING_SEND", null, "SENDER", new Object(), "MSG", message());

        assertEquals("mail", fixture.traceType());
        assertEquals("send", fixture.traceAttrs().get("mail.operation"));
        assertFalse(fixture.traceAttrs().containsKey("server.address"));
        assertFalse(fixture.traceAttrs().containsKey("server.port"));
        List<String> series = GaugeScrape.containing(metrics(), COUNT);
        assertEquals(series.toString(), 1, series.size());
        assertFalse(series.get(0), series.get(0).contains("server_address"));
    }

    @Test
    public void propertiesThatThrowLeaveTheServerOut() {
        start();
        Properties hostile = new Properties() {
            @Override
            public String getProperty(String key) {
                throw new IllegalStateException("hostile");
            }
        };
        run("MAIL_SPRING_SEND", null, "SENDER", new FakeSender(null, -1, null, hostile, null), "MSG", message());

        assertEquals("mail", fixture.traceType());
        assertFalse(fixture.traceAttrs().containsKey("server.address"));
        assertEquals(1, GaugeScrape.containing(metrics(), COUNT).size());
    }

    @Test
    public void aSpringSendOverATransportIsOneSpan() throws Throwable {
        assertOneSpan("MAIL_SPRING_SEND", "MAIL_TRANSPORT_SEND_MESSAGE",
            new Object[]{sender("outer", 25), message()});
    }

    @Test
    public void aStaticSendOverATransportIsOneSpan() throws Throwable {
        assertOneSpan("MAIL_TRANSPORT_SEND", "MAIL_TRANSPORT_SEND_MESSAGE",
            new Object[]{message("mail.smtp.host", "outer")});
    }

    private void assertOneSpan(String outer, String inner, Object[] outerArgs) throws Throwable {
        start();
        NestedCalls calls = new NestedCalls(fixture);
        Object[] innerArgs = {new FakeTransport(new FakeUrlName("smtp", "inner", 25), null), message(), null};
        calls.call(outer, "a.Outer", "send", outerArgs,
            () -> calls.call(inner, "a.Transport", "sendMessage", innerArgs, null));

        assertEquals(calls.spans().toString(), 1, calls.spans().size());
        assertEquals("outer", calls.spans().get(0).attrs.get("server.address"));
        assertEquals(1L, fixture.zabbix("mail.client.calls[outer]"));
        assertEquals(0L, fixture.zabbix("mail.client.calls[inner]"));
    }

    @Test
    public void nothingOfAMessageIsReadOrRecorded() {
        start();
        FakeMessage[] messages = {message("mail.smtp.host", "t"), message()};
        FakeUrlName url = new FakeUrlName("smtp", "u", 25);
        StringBuilder seen = new StringBuilder();
        run("MAIL_SPRING_SEND", null, "SENDER", sender("smtp.test", 25), "MSG", messages);
        seen.append(fixture.traceAttrs());
        run("MAIL_SPRING_SEND", new MailSendException("failed"), "SENDER", sender("smtp.test", 25),
            "MSG", messages[1]);
        seen.append(fixture.traceAttrs());
        run("MAIL_TRANSPORT_SEND", null, "MSG", messages[0]);
        seen.append(fixture.traceAttrs());
        run("MAIL_TRANSPORT_SEND_MESSAGE", null, "TRANSPORT", new FakeTransport(url, null), "MSG", messages[1]);
        seen.append(fixture.traceAttrs());
        seen.append(metrics()).append(fixture.zabbix("mail.client.discovery[]"));

        assertEquals(0, messages[0].forbiddenCalls());
        assertEquals(0, messages[1].forbiddenCalls());
        assertEquals(0, url.userCalls());
        for (String seed : new String[]{FakeMessage.RECIPIENT, "seed-recipient", FakeMessage.SUBJECT,
            FakeMessage.BODY}) {
            assertFalse(seed, seen.toString().contains(seed));
        }
        assertTrue(seen.toString(), seen.toString().contains("smtp.test"));
    }

    @Test
    public void withoutTracingTheProbesStayForTheMetric() {
        start("tracer", "no");
        assertEquals("[MAIL_SPRING_SEND, MAIL_TRANSPORT_SEND, MAIL_TRANSPORT_SEND_MESSAGE]",
            fixture.sdefs().keySet().toString());
        run("MAIL_SPRING_SEND", null, "SENDER", sender("smtp.test", 25), "MSG", message());

        assertNull(fixture.traceType());
        assertEquals(1L, fixture.zabbix("mail.client.calls[smtp.test]"));
    }

    @Test
    public void theGroupSwitchedOffLeavesNoSpanAndNoSeries() throws Throwable {
        start("mail.instrument", "no");

        assertTrue(fixture.sdefs().keySet().toString(), fixture.sdefs().isEmpty());
        assertTrue(metrics().toString(), GaugeScrape.containing(metrics(), "mail_client_").isEmpty());
        assertNull(fixture.agent().getZabbixKeyRegistry().lookup("mail.client.calls"));
    }
}
