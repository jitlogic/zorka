package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.ZicoApplication;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** First start in Local Mode without users: a generated {@code admin}, announced once at WARN. */
@ExtendWith(OutputCaptureExtension.class)
class GeneratedAdminTest {

    private static final Pattern GENERATED = Pattern.compile(
            "WARN .*No zico\\.security\\.users configured: generated local user 'admin' \\(ADMIN\\) with password "
                    + "([A-Za-z0-9_-]{24}); set zico\\.security\\.users to replace it\\.");
    private static final String BOOT_GENERATED = "Using generated security password";

    @Test
    void noUsersGeneratesAnAdminLoggedOnceWhoseBasicLoginWorks(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext app = start()) {
            assertRandomPort(app);
            Matcher line = GENERATED.matcher(output.getOut());
            assertThat(line.find()).as("generated admin WARN line in output").isTrue();
            String password = line.group(1);
            assertThat(line.find()).as("a second generated admin line").isFalse();
            assertThat(output.getAll()).doesNotContain(BOOT_GENERATED);

            HttpResponse<String> response = get(app, "/api/admin/probe", "admin", password);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("\"name\":\"admin\"");
        }
    }

    @Test
    void aConfiguredUserMeansNoGeneratedAdmin(CapturedOutput output) throws Exception {
        try (ConfigurableApplicationContext app = start(TestUsers.properties())) {
            assertRandomPort(app);
            assertThat(output.getAll()).doesNotContain("generated local user").doesNotContain(BOOT_GENERATED);
            assertThat(get(app, "/api/admin/probe", "admin", "anything").statusCode()).isEqualTo(401);
        }
    }

    /**
     * Starts the application with {@code properties} as command-line arguments: unlike
     * {@code SpringApplicationBuilder.properties} (default properties, lowest precedence) they win over
     * {@code application.yml}, so {@code server.port=0} beats its fixed {@code server.port}.
     */
    static ConfigurableApplicationContext start(String... properties) {
        List<String> args = new ArrayList<>(List.of("--server.port=0"));
        for (String property : properties) {
            args.add("--" + property);
        }
        return new SpringApplicationBuilder(ZicoApplication.class, SecurityProbeController.class)
                .run(args.toArray(String[]::new));
    }

    /** {@code application.yml} sets a fixed {@code server.port}; the test must not listen on it. */
    private static void assertRandomPort(ConfigurableApplicationContext app) {
        assertThat(app.getEnvironment().getProperty("server.port")).as("server.port").isEqualTo("0");
    }

    private static HttpResponse<String> get(ConfigurableApplicationContext app, String path, String user,
            String password) throws Exception {
        String port = app.getEnvironment().getProperty("local.server.port");
        String auth = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Authorization", "Basic " + auth).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
