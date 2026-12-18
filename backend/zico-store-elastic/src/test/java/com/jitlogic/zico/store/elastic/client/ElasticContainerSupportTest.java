package com.jitlogic.zico.store.elastic.client;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class ElasticContainerSupportTest {

    @Test
    void containerIsStartedOncePerJvm() {
        var first = ElasticContainerSupport.container();
        var second = ElasticContainerSupport.container();
        assertThat(second).isSameAs(first);
        assertThat(first.isRunning()).isTrue();
        assertThat(ElasticContainerSupport.starts()).isEqualTo(1);
    }

    @Test
    void configAndClientTalkToTheContainerOverHttps() {
        var info = ElasticContainerSupport.client().info();
        assertThat(info.get("version").get("number").asString()).startsWith("9.");
        assertThat(ElasticContainerSupport.config().url().getScheme()).isEqualTo("https");
        assertThat(ElasticContainerSupport.caCertPem()).contains("BEGIN CERTIFICATE");
        assertThat(ElasticContainerSupport.uniquePrefix()).matches("t[0-9a-f]{8}");
    }
}
