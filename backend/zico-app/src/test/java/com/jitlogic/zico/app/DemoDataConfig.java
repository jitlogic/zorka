package com.jitlogic.zico.app;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.console.DemoData;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Loads {@link DemoData} into the context's Store at startup; {@code @Import} it into a test or the demo app. */
@TestConfiguration(proxyBeanMethods = false)
public class DemoDataConfig {

    @Bean
    String demoDataLoaded(AgentSessions sessions) {
        DemoData.load(sessions);
        return "loaded";
    }
}
