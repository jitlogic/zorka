package com.jitlogic.zorka.instrument.apache.camel;

import com.example.camelapp.CamelScenarios;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The Camel fakes route exchanges to their completion, without an agent. */
public class CamelFakesUnitTest {

    private static final Map<String, Object> NONE = Collections.emptyMap();

    @Test
    public void exchangesCompleteOnEveryPath() {
        for (String flags : new String[]{"", "mdc", "caller", "template"}) {
            assertNull(CamelScenarios.send("work,http,seda,wrap,pipeline,sub,redelivered:2", flags, NONE));
            assertNull(CamelScenarios.send("thread:5,http", flags, NONE));
            assertNull(CamelScenarios.send("join,http", flags, NONE));
        }
    }

    @Test
    public void failuresStayOnTheExchange() {
        assertEquals(CamelScenarios.RouteFailure.class.getName(), CamelScenarios.send("fail,http-fail", "", NONE));
        assertEquals(CamelScenarios.SendFailure.class.getName(), CamelScenarios.send("http-fail", "", NONE));
        assertEquals(CamelScenarios.SendFailure.class.getName(), CamelScenarios.stepOnly("seda-fail", ""));
    }
}
