package com.jitlogic.zorka.instrument.db.springdata;

import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.data.rest.core.mapping.RepositoryAwareResourceMetadata;
import org.springframework.data.rest.core.mapping.ResourceMetadata;
import org.springframework.data.rest.webmvc.RootResourceInformation;
import org.springframework.data.rest.webmvc.config.ArgumentResolver;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** The repository and entity of a Data REST request on its HTTP server Span. */
public class SpringDataRestUnitTest {

    private static final String RESOLVER =
        "org.springframework.data.rest.webmvc.config.RootResourceInformationHandlerMethodArgumentResolver";

    private static final class Book {
    }

    private interface BookRepository {
    }

    private HttpDispatchFixture f;
    private long spyErrors;

    @Before
    public void setUp() {
        f = HttpDispatchFixture.start(new String[]{"http", "db/springdata"});
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    @After
    public void tearDown() {
        f.close();
    }

    private Object resolve(RootResourceInformation resolved) {
        try {
            return ((ArgumentResolver) f.instantiate(RESOLVER, resolved)).resolveArgument(null, null, null, null);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Resolves the argument inside a servlet request. @return the attributes of the server Span */
    private Map<String, Object> serve(RootResourceInformation resolved) {
        Object servlet = f.instantiate("com.example.http.TestJakartaServlet",
            (Runnable) () -> assertSame(resolved, resolve(resolved)));
        f.clear();
        ((jakarta.servlet.Servlet) servlet).service(new MvcRequest("GET", "/books/1"), new MvcResponse());
        List<TraceRecord> spans = f.spans();
        assertEquals(1, spans.size());
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        return f.attrs(spans.get(0));
    }

    @Test
    public void theServerSpanNamesTheRepositoryAndItsEntity() {
        Map<String, Object> attrs = serve(new RootResourceInformation(
            new RepositoryAwareResourceMetadata(Book.class, () -> BookRepository.class)));
        assertEquals("BookRepository", attrs.get("spring.data.repository.name"));
        assertEquals("Book", attrs.get("spring.data.entity.name"));
    }

    @Test
    public void metadataWithoutARepositoryLeavesItOut() {
        for (ResourceMetadata metadata : new ResourceMetadata[]{
            () -> Book.class, new RepositoryAwareResourceMetadata(Book.class, null)}) {
            Map<String, Object> attrs = serve(new RootResourceInformation(metadata));
            assertFalse(attrs.toString(), attrs.containsKey("spring.data.repository.name"));
            assertEquals("Book", attrs.get("spring.data.entity.name"));
        }
    }

    @Test
    public void nothingResolvedLeavesBothOut() {
        Map<String, Object> attrs = serve(null);
        assertFalse(attrs.toString(), attrs.containsKey("spring.data.repository.name"));
        assertFalse(attrs.toString(), attrs.containsKey("spring.data.entity.name"));
    }

    @Test
    public void outsideARequestTheResultIsReturnedAllTheSame() {
        RootResourceInformation resolved = new RootResourceInformation(() -> Book.class);
        assertSame(resolved, resolve(resolved));
        assertNull(resolve(null));
        assertEquals(0, f.spans().size());
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
