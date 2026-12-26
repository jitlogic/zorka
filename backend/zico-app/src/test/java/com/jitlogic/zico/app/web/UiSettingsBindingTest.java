package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import com.jitlogic.zico.console.UiSettings;
import com.jitlogic.zico.console.UiSettings.FilterDef;
import com.jitlogic.zico.console.UiSettings.TraceType;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** {@code zico.ui.*} bound into {@link UiSettings} by the bean method of {@link WebConfig}. */
class UiSettingsBindingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(TraceStore.class, () -> new MemoryStore(new MemoryStoreConfig(1L << 20)))
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(WebConfig.class);

    private static final List<String> TYPES = List.of("http", "db", "messaging", "rpc", "graphql", "websocket", "job",
            "async", "integration", "mail", "startup", "spring", "breaker", "app");

    @Test
    void defaultsBindWithoutAnyZicoUiKey() {
        runner.run(ctx -> {
            UiSettings ui = ctx.getBean(UiSettings.class);

            assertThat(ui.pageSize()).isEqualTo(50);
            assertThat(ui.filterDefs()).containsExactly(
                    new FilterDef("component", "Component"), new FilterDef("local.service", "Service"));
            assertThat(ui.traceTypes().keySet()).containsExactlyElementsOf(TYPES);
            ui.traceTypes().forEach((name, t) -> {
                assertThat(t.component()).as(name).isEqualTo(name);
                assertThat(t.icon()).as(name).isEqualTo(name);
            });
            assertThat(ui.traceTypes()).doesNotContainKeys("amqp", "jms", "rest", "soap", "ejb", "camel");
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "http|url.path,url.full,app.operation",
        "db|db.query.text,db.operation.name,code.function.name,app.operation",
        "messaging|messaging.destination.name,messaging.operation.name,app.operation",
        "rpc|rpc.method,rpc.service,app.operation",
        "graphql|graphql.operation.name,graphql.operation.type,app.operation",
        "websocket|url.path,messaging.destination.name,app.operation",
        "job|job.step.name,job.name,app.operation",
        "async|code.function.name,app.operation",
        "integration|integration.endpoint,integration.route,app.operation",
        "mail|mail.operation,app.operation",
        "startup|service.name,app.operation",
        "spring|code.function.name,app.operation",
        "breaker|breaker.name,app.operation",
        "app|app.operation,code.function.name"})
    void renderListsAreThoseOfTheSpec(String type, String render) {
        runner.run(ctx -> assertThat(ctx.getBean(UiSettings.class).traceTypes().get(type).render())
                .containsExactly(render.split(",")));
    }

    @Test
    void settingOneFieldOfOneTraceTypeKeepsTheRest() {
        runner.withPropertyValues("zico.ui.trace-types.http.render=http.path").run(ctx -> {
            UiSettings ui = ctx.getBean(UiSettings.class);

            assertThat(ui.traceTypes().get("http")).isEqualTo(new TraceType("http", List.of("http.path"), "http"));
            assertThat(ui.traceTypes()).hasSize(14);
            assertThat(ui.traceTypes().get("db").render()).containsExactly("db.query.text", "db.operation.name",
                    "code.function.name", "app.operation");
        });
    }

    @Test
    void aConfiguredRenderListReplacesTheWholeList() {
        runner.withPropertyValues("zico.ui.trace-types.http.render=a.b,c.d").run(ctx ->
                assertThat(ctx.getBean(UiSettings.class).traceTypes().get("http").render())
                        .containsExactly("a.b", "c.d"));
    }

    @Test
    void aNewTraceTypeIsAddedAfterTheDefaults() {
        runner.withPropertyValues("zico.ui.trace-types.grpc.component=grpc", "zico.ui.trace-types.grpc.render=rpc.method")
                .run(ctx -> {
                    UiSettings ui = ctx.getBean(UiSettings.class);

                    assertThat(ui.traceTypes()).hasSize(15);
                    assertThat(ui.traceTypes().keySet()).last().isEqualTo("grpc");
                    assertThat(ui.traceTypes().get("grpc"))
                            .isEqualTo(new TraceType("grpc", List.of("rpc.method"), null));
                });
    }

    @Test
    void aConfiguredFilterDefsListReplacesTheDefaults() {
        runner.withPropertyValues("zico.ui.filter-defs[0].attr=http.method",
                "zico.ui.filter-defs[0].description=Method").run(ctx -> {
                    assertThat(ctx.getBean(UiSettings.class).filterDefs())
                            .containsExactly(new FilterDef("http.method", "Method"));
                });
    }

    @Test
    void pageSizeCanBeSet() {
        runner.withPropertyValues("zico.ui.page-size=100")
                .run(ctx -> assertThat(ctx.getBean(UiSettings.class).pageSize()).isEqualTo(100));
    }

    @Test
    void pageSizeOutOfRangeFailsStartup() {
        for (String size : List.of("0", "1001")) {
            runner.withPropertyValues("zico.ui.page-size=" + size).run(ctx -> assertThat(ctx).getFailure()
                    .hasStackTraceContaining("zico.ui.page-size must be 1-1000: " + size));
        }
    }
}
