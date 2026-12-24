package com.jitlogic.zico.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** {@code icon.jte}: one distinct SVG body per Trace Type; anything else renders the default branch. */
class IconTemplateTest {

    static final List<String> TYPES = List.of("http", "db", "messaging", "rpc", "graphql", "websocket", "job", "async",
            "integration", "mail", "startup", "spring", "breaker", "app");

    private static final TemplateEngine ENGINE = TemplateEngine.createPrecompiled(ContentType.Html);

    /** The shapes inside the {@code <svg>} wrapper. */
    private static String body(String name) {
        StringOutput out = new StringOutput();
        ENGINE.render("icon.jte", Map.<String, Object>of("name", name), out);
        String svg = out.toString().trim();
        assertThat(svg).startsWith("<svg ").endsWith("</svg>");
        return svg.substring(svg.indexOf('>') + 1, svg.length() - "</svg>".length()).trim();
    }

    @Test
    void everyTraceTypeHasItsOwnShapeDifferentFromTheDefault() {
        String dflt = body("nope");
        Set<String> seen = new HashSet<>();
        for (String type : TYPES) {
            String b = body(type);
            assertThat(b).as(type).isNotEmpty().isNotEqualTo(dflt);
            assertThat(seen.add(b)).as("%s differs from the others", type).isTrue();
        }
        assertThat(seen).hasSize(14);
    }

    @ParameterizedTest
    @ValueSource(strings = {"amqp", "jms", "ejb", "rest", "soap", "camel"})
    void droppedTraceTypesRenderTheDefaultBranch(String name) {
        assertThat(body(name)).isEqualTo(body("nope"));
    }

    @Test
    void shapesAreInlineSvgWithoutExternalReferences() {
        for (String type : TYPES) {
            assertThat(body(type)).as(type).doesNotContain("href", "url(", "http:", "https:", "<image", "<use");
        }
    }
}
