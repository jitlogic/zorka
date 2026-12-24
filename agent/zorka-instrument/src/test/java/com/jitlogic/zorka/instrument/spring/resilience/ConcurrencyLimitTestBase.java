package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;

/** Module {@code spring/resilience} with {@code metrics}, over fakes of Framework 7's {@code @ConcurrencyLimit}. */
public abstract class ConcurrencyLimitTestBase extends JdbcDispatchBase {

    static final String APP = "com.example.limitapp.ConcurrencyLimitScenarios";

    static final String CALLS = "concurrency_limit_calls_total";
    static final String WAITS = "concurrency_limit_wait_duration_seconds_count";
    static final String WAIT_SUM = "concurrency_limit_wait_duration_seconds_sum";
    static final String IN_PROGRESS = "concurrency_limit_in_progress";

    protected final GaugeScrape scrape = new GaugeScrape();

    @Override
    protected String[] prefixes() {
        return new String[]{"com.example.limitapp.", "org.springframework.util.", "org.springframework.resilience."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder);
    }

    protected void start(String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "modules";
        all[1] = "spring/resilience,metrics";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        scrape.attach(f);
    }

    @After
    public void closeScrape() throws Exception {
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }
}
