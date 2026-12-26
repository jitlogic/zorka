package com.jitlogic.zico.app;

import com.jitlogic.zico.console.DemoData;
import org.springframework.boot.SpringApplication;

/**
 * A demo console on port 8640 with {@link DemoData} in a memory Store and the local user {@code demo} (password
 * {@code demo}): {@code ./mvnw -pl zico-app spring-boot:test-run}.
 */
public final class TestZicoApplication {

    private TestZicoApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.from(ZicoApplication::main).with(DemoDataConfig.class).withAdditionalProfiles("demo")
                .run(args);
    }
}
