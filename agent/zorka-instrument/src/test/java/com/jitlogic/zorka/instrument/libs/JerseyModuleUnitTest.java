package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import org.glassfish.jersey.server.ContainerRequest;
import org.glassfish.jersey.server.ContainerResponse;
import org.glassfish.jersey.server.ExtendedUriInfo;
import org.glassfish.jersey.server.internal.process.RequestProcessingContext;
import org.glassfish.jersey.uri.UriTemplate;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * {@code JERSEY_RESOURCE} through the real dispatch: {@code ResourceMethodInvoker.apply} of a fake Jersey inside a
 * servlet request sets {@code code.function.name} and {@code http.route} on the container's {@code http} server Span,
 * begins no Span of its own, does nothing outside a server request, and leaves the application's return value or
 * exception alone whatever the Jersey getters do.
 */
public class JerseyModuleUnitTest {

    private static final String INVOKER = "org.glassfish.jersey.server.model.ResourceMethodInvoker";

    /** The resource class of the fake invoker. */
    public static class Items {
        public String item(String id) {
            return id;
        }
    }

    private HttpDispatchFixture f;
    private InstrumentFixture plain;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
            f = null;
        }
        if (plain != null) {
            plain.close();
            plain = null;
        }
    }

    private void start() {
        f = HttpDispatchFixture.start(new String[]{"http", "libs/jersey"});
    }

    private static Method itemMethod() {
        try {
            return Items.class.getMethod("item", String.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ExtendedUriInfo info(String... leastSpecificLast) {
        List<UriTemplate> ts = new ArrayList<UriTemplate>();
        for (String t : leastSpecificLast) {
            ts.add(new UriTemplate(t));
        }
        return new ExtendedUriInfo(ts, false);
    }

    private static RequestProcessingContext pctx(Object base, Object info) {
        return new RequestProcessingContext(new ContainerRequest(base, info, false), false);
    }

    /** The invoker, instrumented as the agent would; the application's way of calling it. */
    private Object invoker(Object resourceClass, Object resourceMethod, ContainerResponse response,
                           RuntimeException failure, boolean failGetters) {
        return f.instantiate(INVOKER, resourceClass, resourceMethod, response, failure, failGetters);
    }

    private Object invoker(ContainerResponse response) {
        return invoker(Items.class, itemMethod(), response, null, false);
    }

    private static Object call(Object invoker, boolean bridge, RequestProcessingContext ctx) throws Throwable {
        try {
            Method m = bridge ? invoker.getClass().getMethod("apply", Object.class)
                : invoker.getClass().getMethod("apply", RequestProcessingContext.class);
            return m.invoke(invoker, ctx);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static int classReads(Object invoker) throws Exception {
        return (Integer) invoker.getClass().getMethod("classReads").invoke(invoker);
    }

    /** Dispatches a GET {@code /jersey/items/7} through the servlet begin point, running {@code body} inside. */
    private Map<String, Object> request(final Throwable[] thrown, final Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet",
            (Runnable) () -> {
                try {
                    body.run();
                } catch (RuntimeException | Error e) {
                    thrown[0] = e;
                }
            });
        f.clear();
        servlet.service(new TestRequest("GET", "/jersey/items/7"), new TestResponse(200));
        assertEquals(f.spans().toString(), 1, f.spans().size());
        return f.attrs(f.spans().get(0));
    }

    private Map<String, Object> request(Runnable body) {
        return request(new Throwable[1], body);
    }

    private static Runnable apply(final Object invoker, final boolean bridge, final RequestProcessingContext ctx,
                                  final Object[] result) {
        return () -> {
            try {
                result[0] = call(invoker, bridge, ctx);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException(e);
            }
        };
    }

    // matched request

    @Test
    public void matchedRequestSetsFunctionAndRouteOnTheServerSpanAndNothingElse() throws Exception {
        start();
        Map<String, Object> baseline = request(() -> { });
        ContainerResponse response = new ContainerResponse(200);
        Object invoker = invoker(response);
        Object[] result = new Object[1];

        Map<String, Object> attrs = request(apply(invoker, false,
            pctx(URI.create("/jersey/"), info("/{id}", "/items")), result));

        assertSame(response, result[0]);
        assertEquals(Items.class.getName() + ".item", attrs.get("code.function.name"));
        assertEquals("/jersey/items/{id}", attrs.get("http.route"));
        TreeSet<String> added = new TreeSet<String>(attrs.keySet());
        added.removeAll(baseline.keySet());
        assertEquals(new TreeSet<String>(Arrays.asList("code.function.name", "http.route")), added);
        assertEquals("http", f.type(f.spans().get(0)));
        assertEquals(1L, f.zabbix("http.server.calls[GET,/jersey/items/{id},200]"));
    }

    @Test
    public void bridgeMethodDoesNotRunTheProbeTwice() throws Exception {
        start();
        ContainerResponse response = new ContainerResponse(200);
        Object invoker = invoker(response);
        Object[] result = new Object[1];

        request(apply(invoker, true, pctx(URI.create("/jersey/"), info("/{id}", "/items")), result));

        assertSame(response, result[0]);
        assertEquals(1, classReads(invoker));
    }

    @Test
    public void exceptionOfTheApplicationPassesThrough() throws Exception {
        start();
        IllegalStateException boom = new IllegalStateException("boom");
        Object invoker = invoker(Items.class, itemMethod(), null, boom, false);
        Throwable[] thrown = new Throwable[1];
        Object[] result = new Object[1];

        Map<String, Object> attrs = request(thrown, apply(invoker, false,
            pctx(URI.create("/jersey/"), info("/{id}", "/items")), result));

        assertSame(boom, thrown[0]);
        assertEquals("/jersey/items/{id}", attrs.get("http.route"));
    }

    @Test
    public void exceptionOfTheApplicationPassesThroughWhenTheGettersThrowToo() throws Exception {
        start();
        IllegalStateException boom = new IllegalStateException("boom");
        Object invoker = invoker(Items.class, itemMethod(), null, boom, true);
        Throwable[] thrown = new Throwable[1];
        Object[] result = new Object[1];

        Map<String, Object> attrs = request(thrown, apply(invoker, false, good(), result));

        assertSame(boom, thrown[0]);
        assertFalse(attrs.containsKey("code.function.name"));
        assertEquals("/jersey/items/{id}", attrs.get("http.route"));
    }

    // no server Span

    @Test
    public void withoutAServerSpanNothingIsRecordedAndNoSpanBegun() throws Throwable {
        start();
        ContainerResponse response = new ContainerResponse(200);
        Object invoker = invoker(response);

        Object r = call(invoker, false, pctx(URI.create("/jersey/"), info("/{id}", "/items")));

        assertSame(response, r);
        assertEquals(0, f.spans().size());
        assertEquals("the Probe reads nothing without a server request", 0, classReads(invoker));
        assertEquals(0L, f.zabbix("http.server.calls[]"));
    }

    // group off

    @Test
    public void jaxrsOffRegistersNoJerseyProbe() {
        plain = InstrumentFixture.builder().tracer(true).modules("libs/jersey").prop("jaxrs.instrument", "no").start();
        assertFalse(plain.sdefs().containsKey("JERSEY_RESOURCE"));
    }

    @Test
    public void probeIsInGroupJaxrsAndTheOldProbeIsGone() {
        plain = InstrumentFixture.builder().tracer(true).modules("libs/jersey").start();
        assertEquals("jaxrs", plain.sdefs().get("JERSEY_RESOURCE").getGroup());
        assertFalse(plain.sdefs().containsKey("JERSEY2_SERVICE"));
    }

    // hostile Jersey

    private Map<String, Object> hostileRequest(Object resourceClass, Object resourceMethod, boolean failGetters,
                                               RequestProcessingContext ctx) {
        start();
        ContainerResponse response = new ContainerResponse(200);
        Object invoker = invoker(resourceClass, resourceMethod, response, null, failGetters);
        Object[] result = new Object[1];
        Throwable[] thrown = new Throwable[1];
        Map<String, Object> attrs = request(thrown, apply(invoker, false, ctx, result));
        assertNull(String.valueOf(thrown[0]), thrown[0]);
        assertSame(response, result[0]);
        return attrs;
    }

    private RequestProcessingContext good() {
        return pctx(URI.create("/jersey/"), info("/{id}", "/items"));
    }

    @Test
    public void invokerGettersThatThrowLeaveTheFunctionUnsetAndTheRouteSet() {
        Map<String, Object> attrs = hostileRequest(Items.class, itemMethod(), true, good());

        assertFalse(attrs.containsKey("code.function.name"));
        assertEquals("/jersey/items/{id}", attrs.get("http.route"));
    }

    @Test
    public void invokerGettersOfAWrongTypeLeaveTheFunctionUnset() {
        Map<String, Object> attrs = hostileRequest("not a class", 42, false, good());

        assertFalse(attrs.containsKey("code.function.name"));
        assertEquals("/jersey/items/{id}", attrs.get("http.route"));
    }

    @Test
    public void requestThatThrowsLeavesTheRouteUnsetAndTheFunctionSet() {
        Map<String, Object> attrs = hostileRequest(Items.class, itemMethod(), false,
            new RequestProcessingContext(null, true));

        assertFalse(attrs.containsKey("http.route"));
        assertEquals(Items.class.getName() + ".item", attrs.get("code.function.name"));
    }

    @Test
    public void uriInfoThatThrowsLeavesTheRouteUnset() {
        Map<String, Object> attrs = hostileRequest(Items.class, itemMethod(), false,
            new RequestProcessingContext(new ContainerRequest(URI.create("/jersey/"), null, true), false));

        assertFalse(attrs.containsKey("http.route"));
    }

    @Test
    public void templatesThatThrowOrAreOfAWrongTypeLeaveTheRouteUnset() {
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx(URI.create("/jersey/"),
            new ExtendedUriInfo(null, true))).containsKey("http.route"));
        tearDown();
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx(URI.create("/jersey/"),
            new ExtendedUriInfo("/items", false))).containsKey("http.route"));
        tearDown();
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx(URI.create("/jersey/"),
            new ExtendedUriInfo(Arrays.asList(new UriTemplate("/items"), 42), false))).containsKey("http.route"));
        tearDown();
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx(URI.create("/jersey/"),
            "not an info")).containsKey("http.route"));
    }

    @Test
    public void baseUriOfAWrongTypeOrMissingLeavesTheRouteUnset() {
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx("/jersey/", info("/{id}", "/items")))
            .containsKey("http.route"));
        tearDown();
        assertFalse(hostileRequest(Items.class, itemMethod(), false, pctx(null, info("/{id}", "/items")))
            .containsKey("http.route"));
    }

    @Test
    public void nullContextLeavesTheRouteUnsetAndTheFunctionSet() {
        Map<String, Object> attrs = hostileRequest(Items.class, itemMethod(), false, null);

        assertFalse(attrs.containsKey("http.route"));
        assertEquals(Items.class.getName() + ".item", attrs.get("code.function.name"));
    }

    // route join

    private static String route(String base, String... templatesLeastSpecificLast) {
        return JerseyModule.route(base, Arrays.asList(templatesLeastSpecificLast));
    }

    @Test
    public void routeIsTheBasePathAndTheTemplatesLeastSpecificFirst() {
        assertEquals("/jersey/items/{id}", route("/jersey/", "/{id}", "/items"));
    }

    @Test
    public void rootBaseAndTemplateWithoutLeadingSlash() {
        assertEquals("/items/{id}", route("/", "{id}", "items"));
        assertEquals("/items", route("", "/items"));
    }

    @Test
    public void templateOfASlashOnlyAddsNothing() {
        assertEquals("/jersey/items", route("/jersey/", "/", "/items", "/"));
    }

    @Test
    public void emptyListGivesTheBasePathOnly() {
        assertEquals("/jersey", route("/jersey/"));
        assertEquals("/", route("/"));
        assertEquals("/", route(""));
    }

    @Test
    public void trailingSlashIsDropped() {
        assertEquals("/jersey/items/{id}", route("/jersey", "/{id}/", "/items/"));
    }

    @Test
    public void regexTemplateTextIsKeptAsJerseyGivesIt() {
        assertEquals("/jersey/items/{id: [0-9]+}", route("/jersey/", "/{id: [0-9]+}", "/items"));
    }
}
