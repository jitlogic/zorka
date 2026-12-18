package com.jitlogic.zico.app.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.testkit.AgentProtocol;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;

@ExtendWith(OutputCaptureExtension.class)
class RawDumpRecorderTest {

    private static final String FAILURE = "Raw Dump write";

    @TempDir
    Path dir;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    @Test
    void disabledCreatesNoFile() {
        ZicoDumpProperties props = props(dir.resolve("sub/dump.jsonl"), false);

        new RawDumpRecorder(props, clock).record(AgentProtocol.SUBMIT_TRC, request(), new byte[] {1, 2});

        assertThat(dir.resolve("sub")).doesNotExist();
    }

    @Test
    void aFailingWriteNeitherThrowsNorLogsMoreThanOnceAMinute(CapturedOutput output) throws Exception {
        Path notADir = Files.createFile(dir.resolve("plain"));
        RawDumpRecorder recorder = new RawDumpRecorder(props(notADir.resolve("dump.jsonl"), true), clock);

        recorder.record(AgentProtocol.SUBMIT_TRC, request(), new byte[] {1});
        recorder.record(AgentProtocol.SUBMIT_TRC, request(), new byte[] {2});

        assertThat(errorLines(output)).isEqualTo(1);
    }

    private static long errorLines(CapturedOutput output) {
        return output.getOut().lines().filter(l -> l.contains("ERROR") && l.contains(FAILURE)).count();
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", AgentProtocol.SUBMIT_TRC);
        r.addHeader(AgentProtocol.SESSION_ID, "abc");
        return r;
    }

    private static ZicoDumpProperties props(Path path, boolean enabled) {
        ZicoDumpProperties p = new ZicoDumpProperties();
        p.setEnabled(enabled);
        p.setPath(path);
        return p;
    }
}
