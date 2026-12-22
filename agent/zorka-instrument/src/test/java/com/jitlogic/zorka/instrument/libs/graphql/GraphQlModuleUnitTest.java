package com.jitlogic.zorka.instrument.libs.graphql;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Probes of {@code libs/graphql} on real instrumented executions through the fakes (AC 1). */
public class GraphQlModuleUnitTest extends GraphQlTestBase {

    private static final String QUERY = "graphql_operation_type=\"query\"";
    private static final String MUTATION = "graphql_operation_type=\"mutation\"";
    private static final String ANONYMOUS = "graphql_operation_name=\"(anonymous)\"";

    private static String opName(String name) {
        return "graphql_operation_name=\"" + name + "\"";
    }

    private static String errorType(String type) {
        return "error_type=\"" + type + "\"";
    }

    @Test
    public void aNamedQueryIsOneSpanUnderTheCurrentSpanWithTypeNameAndOneSample() {
        start();
        Map<String, Object> r = run("query", "GetBook", "parent");

        assertEquals(Boolean.TRUE, r.get("response"));
        // the response is built three times from the same input (DefaultExecutionGraphQlResponse, WebGraphQlResponse
        // through super(response), transform()): one Span and one sample show that a repeated construction counts once
        TraceRecord span = onlySpan("graphql");
        TraceRecord parent = onlySpan("http");
        assertEquals(ctx(parent).getTraceIdHex(), ctx(span).getTraceIdHex());
        assertEquals(ctx(parent).getSpanId(), ctx(span).getParentId());
        assertEquals("query", attr(span, "graphql.operation.type"));
        assertEquals("GetBook", attr(span, "graphql.operation.name"));
        assertNull(attr(span, "graphql.operation.error_count"));
        assertFalse(isError(span));
        assertEquals(1L, zabbix("graphql.server.calls[query,GetBook]"));
        assertEquals(0L, zabbix("graphql.server.errors[query,GetBook]"));
        assertEquals(1.0, count(scrape(), QUERY, opName("GetBook")), 0);
    }

    @Test
    public void anExecutionOnAThreadInNoSpanIsARootSpan() {
        start();
        run("query", "GetBook", "");

        TraceRecord span = onlySpan("graphql");
        assertEquals(0L, ctx(span).getParentId());
        assertEquals("query", attr(span, "graphql.operation.type"));
        assertEquals("GetBook", attr(span, "graphql.operation.name"));
        assertEquals(1.0, count(scrape(), QUERY, opName("GetBook")), 0);
    }

    @Test
    public void anAnonymousMutationHasNoNameAttributeAndTheAnonymousLabel() {
        start();
        run("mutation", null, "");

        TraceRecord span = onlySpan("graphql");
        assertEquals("mutation", attr(span, "graphql.operation.type"));
        assertNull(attr(span, "graphql.operation.name"));
        assertEquals(1L, zabbix("graphql.server.calls[mutation,(anonymous)]"));
        assertEquals(1.0, count(scrape(), MUTATION, ANONYMOUS), 0);
    }

    @Test
    public void aValidationFailureHasNoTypeAndTheAnonymousLabelWithItsErrorType() {
        start();
        Map<String, Object> r = run(null, null, "");

        assertEquals(1, r.get("errors"));
        TraceRecord span = onlySpan("graphql");
        assertNull(attr(span, "graphql.operation.type"));
        assertNull(attr(span, "graphql.operation.name"));
        assertTrue(isError(span));
        assertEquals("ValidationError", attr(span, "error.type"));
        assertEquals(1L, attrLong(span, "graphql.operation.error_count"));
        assertEquals(1.0, count(scrape(), ANONYMOUS, errorType("ValidationError")), 0);
    }

    @Test
    public void errorsCountOnTheSpanWithTheFirstClassificationAndAnErrorSample() {
        start();
        run("query", "Failing", "parent", "INTERNAL_ERROR", "DataFetchingException");

        TraceRecord span = onlySpan("graphql");
        assertEquals(2L, attrLong(span, "graphql.operation.error_count"));
        assertTrue(isError(span));
        assertEquals("INTERNAL_ERROR", attr(span, "error.type"));
        assertFalse("a GraphQL error never touches the transport Span", isError(onlySpan("http")));
        assertEquals(1L, zabbix("graphql.server.calls[query,Failing]"));
        assertEquals(1L, zabbix("graphql.server.errors[query,Failing]"));
        assertEquals(1.0, count(scrape(), QUERY, opName("Failing"), errorType("INTERNAL_ERROR")), 0);
    }

    @Test
    public void aNestedExecutionInAFetcherOpensNoSecondSpanAndKeepsTheOuterOperation() {
        start();
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        run("query", "Outer", "nested");

        // the inner execution builds no response: an unguarded inner Async Span would never end and leak
        assertEquals("only the outer execution begins an Async Span", begun + 1,
            AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));

        TraceRecord span = onlySpan("graphql");
        assertEquals("query", attr(span, "graphql.operation.type"));
        assertEquals("Outer", attr(span, "graphql.operation.name"));
        assertEquals(1L, zabbix("graphql.server.calls[query,Outer]"));
        assertEquals(0.0, count(scrape(), MUTATION, opName("Inner")), 0);
    }

    @Test
    public void aGraphQlErrorThrownOutOfTheExecutionBecomesAnErrorSpanWithoutOperation() {
        start();
        Map<String, Object> r = run("query", "Aborted", "abort");

        assertEquals(1, r.get("errors"));
        TraceRecord span = onlySpan("graphql");
        assertTrue(isError(span));
        assertEquals("ExecutionAborted", attr(span, "error.type"));
        assertEquals(1.0, count(scrape(), ANONYMOUS, errorType("ExecutionAborted")), 0);
    }

    @Test
    public void aFailureWithoutResponseEndsNoSpanAndRecordsNoSample() {
        start();
        Map<String, Object> r = run("query", "Lost", "fail");

        assertEquals(Boolean.FALSE, r.get("response"));
        assertTrue(describe(out), spans("graphql").isEmpty());
        assertEquals(0.0, count(scrape(), QUERY, opName("Lost")), 0);
    }

    @Test
    public void theDocumentAndVariablesAreNeverRead() {
        start();
        assertEquals(0, run("query", "GetBook", "parent,nested").get("privateReads"));
        assertEquals(0, run(null, null, "").get("privateReads"));
        assertEquals(0, run("query", "Failing", "", "INTERNAL_ERROR").get("privateReads"));
        assertEquals(3, spans("graphql").size());
        for (TraceRecord s : spans("graphql")) {
            assertNull(attr(s, "graphql.document"));
        }
    }

    @Test
    public void aSynchronousThrowKeepsTheCallersExceptionAndLeavesTheNextExecutionItsOwn() {
        start();

        Map<String, Object> thrown = run("query", "Thrown", "throw");

        assertEquals("the caller gets the very exception instance", Boolean.TRUE, thrown.get("sameThrown"));
        assertTrue(describe(out), spans("graphql").isEmpty());
        assertEquals(0.0, count(scrape(), QUERY, opName("Thrown")), 0);

        // same thread: the guard is released, and nothing of the failed execution is recorded
        run("mutation", "Next", "");

        TraceRecord span = onlySpan("graphql");
        assertEquals("mutation", attr(span, "graphql.operation.type"));
        assertEquals("Next", attr(span, "graphql.operation.name"));
        assertEquals(1L, zabbix("graphql.server.calls[mutation,Next]"));
        assertEquals(1.0, count(scrape(), MUTATION, opName("Next")), 0);
        assertEquals(0.0, count(scrape(), QUERY, opName("Thrown")), 0);
    }

    @Test
    public void hostileOperationAndErrorsLeaveTheCallsUnchangedAndEndTheSpan() {
        start();
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("query", "Hostile", "hostileOperation,hostileError", "INTERNAL_ERROR");

        assertEquals(Boolean.TRUE, r.get("response"));
        assertEquals(Boolean.TRUE, r.get("sameInput"));
        assertEquals(2, r.get("errors"));
        TraceRecord span = onlySpan("graphql");
        assertNull(attr(span, "graphql.operation.type"));
        assertNull(attr(span, "graphql.operation.name"));
        assertTrue(isError(span));
        assertEquals("_OTHER", attr(span, "error.type"));
        assertEquals(2L, attrLong(span, "graphql.operation.error_count"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(1.0, count(scrape(), ANONYMOUS, errorType("_OTHER")), 0);
    }

    @Test
    public void aResultWhoseErrorsCannotBeReadIsASuccess() {
        start();
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("query", "GetBook", "hostileResult");

        assertEquals(Boolean.TRUE, r.get("response"));
        TraceRecord span = onlySpan("graphql");
        assertFalse(isError(span));
        assertEquals("GetBook", attr(span, "graphql.operation.name"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(1L, zabbix("graphql.server.calls[query,GetBook]"));
    }

    @Test
    public void withTheGroupOffNoProbeIsRegisteredAndNothingIsExported() {
        start("graphql.instrument", "no");
        run("query", "GetBook", "parent");

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("GRAPHQL_"));
        }
        assertTrue(spans("graphql").isEmpty());
        assertEquals(1, spans("http").size());
        for (String l : scrape()) {
            assertFalse(l, l.startsWith("graphql_"));
        }
    }

    @Test
    public void withTheTracerOffNoProbeIsRegistered() {
        start("tracer", "no");

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("GRAPHQL_"));
        }
    }

    private long attrLong(TraceRecord r, String name) {
        Object v = attr(r, name);
        return v instanceof Number ? ((Number) v).longValue() : -1L;
    }
}
