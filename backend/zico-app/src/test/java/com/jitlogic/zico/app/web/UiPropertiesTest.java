package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.web.UiProperties.FilterDef;
import com.jitlogic.zico.app.web.UiProperties.TraceType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class UiPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(WebConfig.class);

    private static final List<String> TYPES = List.of("http", "db", "messaging", "rpc", "graphql", "websocket", "job",
            "async", "integration", "mail", "startup", "spring", "breaker");

    @Test
    void defaultsBindWithoutAnyZicoUiKey() {
        runner.run(ctx -> {
            UiProperties ui = ctx.getBean(UiProperties.class);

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
        "http|url.path,url.full",
        "db|db.query.text,db.operation.name",
        "messaging|messaging.destination.name,messaging.operation.name",
        "rpc|rpc.method,rpc.service",
        "graphql|graphql.operation.name,graphql.operation.type",
        "websocket|url.path,messaging.destination.name",
        "job|job.name",
        "async|code.function.name",
        "integration|integration.endpoint,integration.route",
        "mail|mail.operation",
        "startup|service.name",
        "spring|code.function.name",
        "breaker|breaker.name"})
    void renderListsAreThoseOfTheSpec(String type, String render) {
        runner.run(ctx -> assertThat(ctx.getBean(UiProperties.class).traceTypes().get(type).render())
                .containsExactly(render.split(",")));
    }

    @Test
    void settingOneFieldOfOneTraceTypeKeepsTheRest() {
        runner.withPropertyValues("zico.ui.trace-types.http.render=http.path").run(ctx -> {
            UiProperties ui = ctx.getBean(UiProperties.class);

            assertThat(ui.traceTypes().get("http")).isEqualTo(new TraceType("http", List.of("http.path"), "http"));
            assertThat(ui.traceTypes()).hasSize(13);
            assertThat(ui.traceTypes().get("db").render()).containsExactly("db.query.text", "db.operation.name");
        });
    }

    @Test
    void aConfiguredRenderListReplacesTheWholeList() {
        runner.withPropertyValues("zico.ui.trace-types.http.render=a.b,c.d").run(ctx ->
                assertThat(ctx.getBean(UiProperties.class).traceTypes().get("http").render())
                        .containsExactly("a.b", "c.d"));
    }

    @Test
    void aNewTraceTypeIsAddedAfterTheDefaults() {
        runner.withPropertyValues("zico.ui.trace-types.grpc.component=grpc", "zico.ui.trace-types.grpc.render=rpc.method")
                .run(ctx -> {
                    UiProperties ui = ctx.getBean(UiProperties.class);

                    assertThat(ui.traceTypes()).hasSize(14);
                    assertThat(ui.traceTypes().keySet()).last().isEqualTo("grpc");
                    assertThat(ui.traceTypes().get("grpc"))
                            .isEqualTo(new TraceType("grpc", List.of("rpc.method"), null));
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
