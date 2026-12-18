package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.ZicoMain;
import org.junit.jupiter.api.Test;

class ZicoMainTest {

    @Test
    void noArgumentsStartTheServer() {
        assertThat(ZicoMain.serverArgs(new String[] {})).isEmpty();
    }

    @Test
    void serveStartsTheServerAndPassesTheRestUnchanged() {
        assertThat(ZicoMain.serverArgs(new String[] {"serve"})).isEmpty();
        assertThat(ZicoMain.serverArgs(new String[] {"serve", "--x", "--server.port=1"}))
                .containsExactly("--x", "--server.port=1");
    }

    @Test
    void optionsOtherThanHelpAndVersionStartTheServer() {
        assertThat(ZicoMain.serverArgs(new String[] {"--server.port=1"})).containsExactly("--server.port=1");
        assertThat(ZicoMain.serverArgs(new String[] {"--zico.store.type=files", "--x"}))
                .containsExactly("--zico.store.type=files", "--x");
    }

    @Test
    void helpVersionAndCommandsAreToolCommands() {
        assertThat(ZicoMain.serverArgs(new String[] {"--help"})).isNull();
        assertThat(ZicoMain.serverArgs(new String[] {"--version"})).isNull();
        assertThat(ZicoMain.serverArgs(new String[] {"search", "--dir", "x"})).isNull();
        assertThat(ZicoMain.serverArgs(new String[] {"bogus"})).isNull();
    }

    @Test
    void helpPrintsUsageOfEveryCommandAndExitsZero() {
        CliRun r = CliRun.of("--help");
        assertThat(r.code).isZero();
        assertThat(r.out).contains("serve");
        for (String cmd : new String[] {"serve"}) {
            CliRun c = CliRun.of(cmd, "--help");
            assertThat(c.code).as(cmd).isZero();
            assertThat(c.out).as(cmd).contains("Usage: zico " + cmd);
        }
    }

    @Test
    void versionPrintsOneLine() {
        CliRun r = CliRun.of("--version");
        assertThat(r.code).isZero();
        assertThat(r.out.strip()).isNotEmpty().doesNotContain("\n");
    }

    @Test
    void unknownCommandAndNoCommandExitTwo() {
        CliRun r = CliRun.of("bogus");
        assertThat(r.code).isEqualTo(2);
        assertThat(r.out).isEmpty();
        assertThat(r.err).contains("bogus");
        assertThat(CliRun.of().code).isEqualTo(2);
    }

    @Test
    void serveReachedThroughRunExitsTwo() {
        assertThat(CliRun.of("serve").code).isEqualTo(2);
    }
}
