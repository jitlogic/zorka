package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import static org.junit.Assert.assertFalse;

/** Module {@code spring/resilience}: the switch of its Probe Group {@code resilience}. */
public class SpringResilienceModuleUnitTest extends RetryTestBase {

    @Test
    public void withTheGroupOffNothingIsRegisteredOrDeclared() throws Exception {
        start("resilience.instrument", "no");
        IllegalStateException failure = new IllegalStateException("application");
        assertNoRetry(traced(() -> call("retry", true, "op", 2, failure)));
        assertNoRetry(traced(() -> call("framework", "op", 2, failure)));

        assertNothingCounted();
        ModuleCatalog.Entry entry = BuiltinModules.catalog().entries().stream()
            .filter(e -> e.id().equals("spring/resilience")).findFirst().get();
        for (String line : ModuleSnapshot.lines(f, entry)) {
            assertFalse(line, line.startsWith("sdef SPRING_RETRY") || line.startsWith("sdef FW_RETRY")
                || line.startsWith("sdef FW_LIMIT") || line.startsWith("gaugeset concurrency_limit")
                || line.startsWith("metric ")
                && (line.contains("retry") || line.contains("concurrency_limit")));
        }
    }
}
