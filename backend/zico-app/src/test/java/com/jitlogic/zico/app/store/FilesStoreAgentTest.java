package com.jitlogic.zico.app.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.Fixtures;
import com.jitlogic.zico.testkit.ReplayClient;
import com.jitlogic.zico.testkit.ReplayResult;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** {@code zico.store.type=files}: agent traffic ends up as a JSON Lines segment. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "zico.store.type=files")
@DirtiesContext
class FilesStoreAgentTest {

    /** Deleted after the class; {@link DirtiesContext} closes the context and its Store first. */
    @TempDir
    static Path DIR;

    @DynamicPropertySource
    static void filesDir(DynamicPropertyRegistry registry) {
        registry.add("zico.store.files.dir", () -> DIR.toString());
    }

    @Value("${local.server.port}")
    int port;

    @Test
    void traces1ReplayGivesOneSegmentWithItsSpan() throws Exception {
        List<ReplayResult> results = new ReplayClient(URI.create("http://localhost:" + port))
                .replay(Fixtures.traces1());

        assertThat(results).extracting(ReplayResult::status).containsExactly(202, 202);
        List<Path> segments;
        try (Stream<Path> s = Files.list(DIR)) {
            segments = s.toList();
        }
        assertThat(segments).hasSize(1);
        assertThat(segments.get(0).getFileName().toString()).matches("spans-\\d{8}-\\d{6}-000001\\.jsonl");
        List<String> lines = Files.readAllLines(segments.get(0));
        assertThat(lines).hasSize(1);
        assertThat(JsonMapper.builder().build().readTree(lines.get(0)).get("traceId").asString())
                .isEqualTo("e510919ee436643e6ff5f80e5f8357a2");
    }
}
