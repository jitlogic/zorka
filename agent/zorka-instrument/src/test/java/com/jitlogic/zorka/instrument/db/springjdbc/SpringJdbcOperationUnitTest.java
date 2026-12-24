package com.jitlogic.zorka.instrument.db.springjdbc;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SpringJdbcOperationUnitTest extends SpringJdbcTestBase {

    private static final String[] TEMPLATE = {"batchUpdate", "call", "execute", "query", "queryForList", "queryForMap",
        "queryForObject", "queryForRowSet", "queryForStream", "update"};

    private static final String[] NAMED = {"batchUpdate", "execute", "query", "queryForList", "queryForMap",
        "queryForObject", "queryForRowSet", "queryForStream", "update"};

    private void assertOperation(String api, String method, String value) {
        out.clear();
        assertEquals(method, call("run", api, method, source, null));
        assertEquals(api + " " + method + "\n" + describe(), Collections.singletonList(value), operations());
    }

    @Test
    public void everyTemplateMethodNamesItselfOnTheJdbcSpan() {
        start();
        for (String method : TEMPLATE) {
            assertOperation("JdbcTemplate", method, "JdbcTemplate." + method);
        }
        for (String method : NAMED) {
            assertOperation("NamedParameterJdbcTemplate", method, "NamedParameterJdbcTemplate." + method);
        }
        assertNoSpyErrors();
    }

    @Test
    public void everyClientChainNamesTheMethodThatRuns() {
        start();
        Map<String, String> chains = new LinkedHashMap<String, String>();
        chains.put("query(extractor)", "JdbcClient.query");
        chains.put("update", "JdbcClient.update");
        chains.put("batch.update", "JdbcClient.batch");
        chains.put("listOfRows", "JdbcClient.listOfRows");
        chains.put("rowSet", "JdbcClient.rowSet");
        chains.put("singleColumn", "JdbcClient.singleColumn");
        chains.put("singleRow", "JdbcClient.singleRow");
        chains.put("singleValue", "JdbcClient.singleColumn");
        chains.put("optionalValue", "JdbcClient.singleColumn");
        chains.put("list", "JdbcClient.list");
        chains.put("stream", "JdbcClient.stream");
        chains.put("single", "JdbcClient.list");
        chains.put("optional", "JdbcClient.list");
        chains.put("set", "JdbcClient.list");
        for (Map.Entry<String, String> chain : chains.entrySet()) {
            assertOperation("JdbcClient", chain.getKey(), chain.getValue());
        }
        assertNoSpyErrors();
    }

    @Test
    public void theFrameIsClosedAfterAReturnAndAfterTheVeryException() {
        start();
        for (String api : new String[]{"JdbcTemplate", "NamedParameterJdbcTemplate", "JdbcClient"}) {
            String method = "JdbcClient".equals(api) ? "list" : "update";
            call("run", api, method, source, null);
            assertNoOperationLeft();

            IllegalStateException failure = new IllegalStateException("application");
            try {
                call("run", api, method, source, failure);
                fail("no exception");
            } catch (IllegalStateException e) {
                assertSame(failure, e);
            }
            assertNoOperationLeft();
        }
        assertNoSpyErrors();
    }

    @Test
    public void aTemplateCallInsideACallbackKeepsTheOuterName() {
        start();
        out.clear();
        assertEquals("query", call("callback", source));
        assertEquals(describe(), Arrays.<Object>asList("NamedParameterJdbcTemplate.query",
            "NamedParameterJdbcTemplate.query"), operations());
        assertNoOperationLeft();
    }

    @Test
    public void withTheGroupOffNoProbeIsRegistered() {
        start("spring.jdbc.instrument", "no");
        assertEquals(Collections.emptyList(), probes());
        assertOperation("JdbcTemplate", "update", null);
    }

    @Test
    public void withTheTracerOffNoProbeIsRegistered() {
        startWithoutTracing();
        assertEquals(Collections.emptyList(), probes());
    }

    @Test
    public void oneProbePerApiAndMethod() {
        start();
        assertEquals(10 + 9 + 2 + 4 + 2 + 1, probes().size());
        assertTrue(probes().toString(), probes().containsAll(Arrays.asList("SPRING_JDBC_TEMPLATE_QUERY_FOR_OBJECT",
            "SPRING_JDBC_NAMED_TEMPLATE_UPDATE", "SPRING_JDBC_CLIENT_LIST_OF_ROWS", "SPRING_JDBC_CLIENT_BATCH")));
    }
}
