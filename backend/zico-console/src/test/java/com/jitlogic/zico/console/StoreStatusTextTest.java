package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.StoreStatus;
import org.junit.jupiter.api.Test;

class StoreStatusTextTest {

    private static final long MB = 1024L * 1024;

    @Test
    void showsTypeSizesSpansAndSessions() {
        StoreStatus s = new StoreStatus("memory", true, 12034, 412 * MB, 1536 * MB, null);

        assertThat(StoreStatusText.of(s, 3)).isEqualTo("store: memory · 412 MB / 1.5 GB · 12034 spans · 3 sessions");
    }

    @Test
    void leavesOutUnknownParts() {
        assertThat(StoreStatusText.of(new StoreStatus("elastic", true, -1, -1, -1, null), 0))
                .isEqualTo("store: elastic · 0 sessions");
        assertThat(StoreStatusText.of(new StoreStatus("files", true, 5, 2048, -1, null), 1))
                .isEqualTo("store: files · 2.0 KB · 5 spans · 1 sessions");
        assertThat(StoreStatusText.of(new StoreStatus("memory", true, 5, -1, 65 * MB, null), 1))
                .isEqualTo("store: memory · max 65 MB · 5 spans · 1 sessions");
    }

    @Test
    void sizesUseBinaryUnitsWithOneDecimalBelowTen() {
        assertThat(StoreStatusText.size(0)).isEqualTo("0 B");
        assertThat(StoreStatusText.size(1023)).isEqualTo("1023 B");
        assertThat(StoreStatusText.size(1536)).isEqualTo("1.5 KB");
        assertThat(StoreStatusText.size(10 * 1024)).isEqualTo("10 KB");
        assertThat(StoreStatusText.size(412 * MB)).isEqualTo("412 MB");
        assertThat(StoreStatusText.size(3L * 1024 * MB)).isEqualTo("3.0 GB");
    }

    @Test
    void sizesRoundBeforeChoosingTheUnitAndTheDecimal() {
        assertThat(StoreStatusText.size(MB - 1)).isEqualTo("1.0 MB");
        assertThat(StoreStatusText.size(10 * MB - 1)).isEqualTo("10 MB");
        assertThat(StoreStatusText.size(1023L * 1024 + 1000)).isEqualTo("1.0 MB");
        assertThat(StoreStatusText.size(1023)).isEqualTo("1023 B");
    }
}
