package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.console.ExceptionView.Block;
import com.jitlogic.zico.collector.ExceptionInfo;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExceptionViewTest {

    private static List<String> frames(int n) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add("a.B.m" + i + " (B.java:" + i + ")");
        }
        return out;
    }

    @Test
    void framesBeyondTheCapAreCountedAndAppearAsMoreLinesInBlocksAndCopyText() {
        ExceptionInfo cause = new ExceptionInfo("java.io.IOException", "disk", frames(205), null);
        ExceptionInfo top = new ExceptionInfo("java.lang.IllegalStateException", null, frames(2), cause);

        ExceptionView view = ExceptionView.of(top);

        assertThat(view.blocks()).hasSize(2);
        Block first = view.blocks().get(0);
        assertThat(first.cause()).isFalse();
        assertThat(first.head()).isEqualTo("java.lang.IllegalStateException");
        assertThat(first.frames()).hasSize(2);
        assertThat(first.omitted()).isZero();
        Block second = view.blocks().get(1);
        assertThat(second.cause()).isTrue();
        assertThat(second.head()).isEqualTo("java.io.IOException: disk");
        assertThat(second.frames()).hasSize(ExceptionView.MAX_FRAMES);
        assertThat(second.omitted()).isEqualTo(5);

        List<String> lines = view.copyText().lines().toList();
        assertThat(lines.get(0)).isEqualTo("java.lang.IllegalStateException");
        assertThat(lines.get(1)).isEqualTo("\tat a.B.m0 (B.java:0)");
        assertThat(lines.get(3)).isEqualTo("Caused by: java.io.IOException: disk");
        assertThat(lines).hasSize(1 + 2 + 1 + 200 + 1);
        assertThat(lines.get(lines.size() - 1)).isEqualTo("\t... 5 more");
        assertThat(view.copyText()).doesNotContain("m200 ").doesNotContain("m204 ");
    }

    @Test
    void anExceptionWithinTheCapHasNoMoreLine() {
        ExceptionView view = ExceptionView.of(new ExceptionInfo("X", "y", frames(3), null));

        assertThat(view.blocks().get(0).omitted()).isZero();
        assertThat(view.copyText()).isEqualTo("X: y\n\tat a.B.m0 (B.java:0)\n\tat a.B.m1 (B.java:1)\n\tat a.B.m2 (B.java:2)");
    }
}
