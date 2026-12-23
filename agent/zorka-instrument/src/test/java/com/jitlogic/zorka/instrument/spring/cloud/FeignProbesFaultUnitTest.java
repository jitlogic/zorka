package com.jitlogic.zorka.instrument.spring.cloud;

import com.example.feignapp.Answer;
import com.example.feignapp.UserApi;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import feign.Client;
import feign.MethodMetadata;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import feign.Target;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

/**
 * Failures inside Probe {@code FEIGN_CLIENT}, forced by accessors that throw on every path it reads: the Feign call runs
 * and ends as without the agent, and no request stays open. The fault-injection kit ({@code FaultInjectionUnitTest})
 * covers every processor with nulls, wrong types and hostile objects.
 */
public class FeignProbesFaultUnitTest {

    private static final String URL = "http://svc:81/a";

    private static final class HostileRequest extends Request {
        HostileRequest() {
            super(null, null, null);
        }

        @Override
        public HttpMethod httpMethod() {
            throw new IllegalStateException("httpMethod");
        }

        @Override
        public String url() {
            throw new IllegalStateException("url");
        }

        @Override
        public RequestTemplate requestTemplate() {
            throw new IllegalStateException("requestTemplate");
        }
    }

    private static final class HostileTemplate extends RequestTemplate {
        HostileTemplate() {
            super(null, null);
        }

        @Override
        public MethodMetadata methodMetadata() {
            throw new IllegalStateException("methodMetadata");
        }

        @Override
        public Target<?> feignTarget() {
            throw new IllegalStateException("feignTarget");
        }
    }

    private static final class HostileMetadata extends MethodMetadata {
        HostileMetadata() {
            super(null);
        }

        @Override
        public Method method() {
            throw new IllegalStateException("method");
        }
    }

    private static final class HostileTarget implements Target<Object> {
        @Override
        public Class<Object> type() {
            throw new IllegalStateException("type");
        }
    }

    private static final class HostileResponse extends Response {
        HostileResponse() {
            super(0);
        }

        @Override
        public int status() {
            throw new IllegalStateException("status");
        }
    }

    private HttpDispatchFixture f;

    @Before
    public void setUp() {
        f = HttpDispatchFixture.start(new String[]{"http", "spring/cloud"});
    }

    @After
    public void tearDown() {
        f.close();
    }

    private Client client(Answer answer) {
        return (Client) f.instantiate("com.example.feignapp.FixtureClient", null, 0, null, answer);
    }

    private void assertOneClosedRequest() {
        assertEquals("the Probe ran", 1, f.spans().size());
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
        f.clear();
    }

    @Test
    public void aThrowingRequestReachesTheClient() throws Exception {
        MethodMetadata user = new MethodMetadata(UserApi.class.getMethod("user", String.class));
        Request[] requests = {
            null,
            new HostileRequest(),
            new Request(null, null, new HostileTemplate()),
            new Request(Request.HttpMethod.GET, URL, new RequestTemplate(new HostileMetadata(), null)),
            new Request(Request.HttpMethod.GET, URL, new RequestTemplate(user, new HostileTarget()))};
        Response response = new Response(200);

        for (Request r : requests) {
            assertSame(response, client(() -> response).execute(r, null));
            assertOneClosedRequest();
        }
    }

    @Test
    public void aThrowingOrMissingResponseReachesTheCaller() throws IOException {
        for (Response response : new Response[]{null, new HostileResponse()}) {
            assertSame(response, client(() -> response).execute(new Request(Request.HttpMethod.GET, URL, null), null));
            assertOneClosedRequest();
        }
    }

    @Test
    public void anExceptionWhoseAccessorsThrowReachesTheCaller() {
        FaultValues.HostileThrowable boom = new FaultValues.HostileThrowable();
        Throwable thrown = null;
        try {
            client(() -> {
                throw FeignProbesFaultUnitTest.<RuntimeException>sneaky(boom);
            }).execute(new Request(Request.HttpMethod.GET, URL, new HostileTemplate()), null);
        } catch (Throwable t) {
            thrown = t;
        }

        assertSame(boom, thrown);
        assertOneClosedRequest();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }
}
