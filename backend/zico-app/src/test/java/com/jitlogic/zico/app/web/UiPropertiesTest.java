package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.web.UiProperties.FilterDef;
import com.jitlogic.zico.app.web.UiProperties.TraceType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class UiPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(WebConfig.class);

    @Test
    void defaultsBindWithoutAnyZicoUiKey() {
        runner.run(ctx -> {
            UiProperties ui = ctx.getBean(UiProperties.class);

            assertThat(ui.pageSize()).isEqualTo(50);
            assertThat(ui.filterDefs()).containsExactly(
                    new FilterDef("component", "Component"), new FilterDef("local.service", "Service"));
            assertThat(ui.traceTypes()).containsOnlyKeys("http", "db", "amqp", "spring", "breaker", "job", "jms", "ejb");
            assertThat(ui.traceTypes().keySet())
                    .containsExactly("http", "db", "amqp", "spring", "breaker", "job", "jms", "ejb");
            assertThat(ui.traceTypes().get("http")).isEqualTo(new TraceType("http", "http.url", "http"));
            assertThat(ui.traceTypes().get("db")).isEqualTo(new TraceType("db", "db.statement", "db"));
            assertThat(ui.traceTypes().get("spring")).isEqualTo(new TraceType("spring", "method", "spring"));
            assertThat(ui.traceTypes().get("ejb")).isEqualTo(new TraceType("ejb", "call.method", "ejb"));
        });
    }

    @Test
    void settingOneFieldOfOneTraceTypeKeepsTheRest() {
        runner.withPropertyValues("zico.ui.trace-types.http.render=http.path").run(ctx -> {
            UiProperties ui = ctx.getBean(UiProperties.class);

            assertThat(ui.traceTypes().get("http")).isEqualTo(new TraceType("http", "http.path", "http"));
            assertThat(ui.traceTypes()).hasSize(8);
            assertThat(ui.traceTypes().get("db")).isEqualTo(new TraceType("db", "db.statement", "db"));
        });
    }

    @Test
    void aNewTraceTypeIsAddedAfterTheDefaults() {
        runner.withPropertyValues("zico.ui.trace-types.grpc.component=grpc", "zico.ui.trace-types.grpc.render=rpc.method")
                .run(ctx -> {
                    UiProperties ui = ctx.getBean(UiProperties.class);

                    assertThat(ui.traceTypes()).hasSize(9);
                    assertThat(ui.traceTypes().keySet()).last().isEqualTo("grpc");
                    assertThat(ui.traceTypes().get("grpc")).isEqualTo(new TraceType("grpc", "rpc.method", null));
                });
    }

    @Test
    void aConfiguredFilterDefsListReplacesTheDefaults() {
        runner.withPropertyValues("zico.ui.filter-defs[0].attr=http.method",
                "zico.ui.filter-defs[0].description=Method").run(ctx -> {
                    assertThat(ctx.getBean(UiProperties.class).filterDefs())
                            .containsExactly(new FilterDef("http.method", "Method"));
                });
    }

    @Test
    void pageSizeCanBeSet() {
        runner.withPropertyValues("zico.ui.page-size=100")
                .run(ctx -> assertThat(ctx.getBean(UiProperties.class).pageSize()).isEqualTo(100));
    }

    @Test
    void pageSizeOutOfRangeFailsStartup() {
        runner.withPropertyValues("zico.ui.page-size=0").run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("zico.ui.page-size=1001").run(ctx -> assertThat(ctx).hasFailed());
    }
}
