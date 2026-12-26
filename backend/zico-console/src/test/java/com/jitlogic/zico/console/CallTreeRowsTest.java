package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.console.CallTreeRows.Heat;
import com.jitlogic.zico.console.CallTreeRows.Row;
import com.jitlogic.zico.collector.ExceptionInfo;
import com.jitlogic.zico.collector.extract.MethodCall;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CallTreeRowsTest {

    private static MethodCall call(String method, long ns, MethodCall... children) {
        return new MethodCall(method, ns, 0, false, Map.of(), null, List.of(children));
    }

    @Test
    void rowsComeDepthFirstInWireOrderWithTheirDepth() {
        MethodCall root = call("root()", 1000,
                call("a()", 500, call("a1()", 100), call("a2()", 50)),
                call("b()", 300, call("b1()", 10)));

        CallTreeRows rows = CallTreeRows.of(root, 100);

        assertThat(rows.rows()).extracting(Row::method)
                .containsExactly("root()", "a()", "a1()", "a2()", "b()", "b1()");
        assertThat(rows.rows()).extracting(Row::depth).containsExactly(0, 1, 2, 2, 1, 2);
        assertThat(rows.rows()).extracting(Row::hasChildren)
                .containsExactly(true, true, false, false, true, false);
        assertThat(rows.more()).isZero();
    }

    @Test
    void rowCarriesDurationErrorAttributesSortedByKeyAndException() {
        ExceptionInfo ex = new ExceptionInfo("java.io.IOException", "boom", List.of("a.B.c (B.java:1)"), null);
        MethodCall leaf = new MethodCall("x.Y.z()", 6_900_000, 0, true, Map.of("b", "2", "a", "1"), ex, List.of());

        Row row = CallTreeRows.of(call("root()", 10_000_000, leaf), 10).rows().get(1);

        assertThat(row.duration()).isEqualTo("6.9 ms");
        assertThat(row.error()).isTrue();
        assertThat(row.attrs().keySet()).containsExactly("a", "b");
        assertThat(row.exception()).isSameAs(ex);
    }

    @Test
    void percentTextIsFlooredAndNeverOverstates() {
        assertThat(pctText(1_000_000, 1_000_000)).isEqualTo("100%");
        assertThat(pctText(1_000_000, 702_000)).isEqualTo("70%");
        assertThat(pctText(1_000_000, 4_000)).isEqualTo("0.4%");
        assertThat(pctText(1_000_000, 0)).isEqualTo("0%");
        assertThat(pctText(1_000_000, 1)).as("a tiny share shows as 0.1%").isEqualTo("0.1%");
        assertThat(pctText(1_000_000, 10_000)).isEqualTo("1%");
        assertThat(pctText(1_000_000, 19_999)).isEqualTo("1%");
        assertThat(pctText(1_000_000, 9_999)).isEqualTo("0.9%");
    }

    @Test
    void zeroRootDurationGivesZeroPercentEverywhere() {
        CallTreeRows rows = CallTreeRows.of(call("root()", 0, call("a()", 0)), 10);

        assertThat(rows.rows()).extracting(Row::pctText).containsExactly("0%", "0%");
        assertThat(rows.rows()).extracting(Row::heat).containsOnly(Heat.LOW);
    }

    @Test
    void heatBoundsAreSixtyAndTwentyPercentOfTheRawShare() {
        assertThat(heat(60.0)).isEqualTo(Heat.HIGH);
        assertThat(heat(59.9)).isEqualTo(Heat.MID);
        assertThat(heat(20.0)).isEqualTo(Heat.MID);
        assertThat(heat(19.9)).isEqualTo(Heat.LOW);
        assertThat(Heat.HIGH.cssClass()).isEqualTo("heat-hi");
        assertThat(Heat.MID.cssClass()).isEqualTo("heat-mid");
        assertThat(Heat.LOW.cssClass()).isEqualTo("heat-lo");
    }

    @Test
    void aHugeTreeIsCutAtMaxRowsAndTheRestIsCounted() {
        List<MethodCall> kids = new ArrayList<>();
        for (int i = 0; i < 24_999; i++) {
            kids.add(call("k" + i + "()", 1));
        }
        MethodCall root = new MethodCall("root()", 1_000_000, 0, false, Map.of(), null, kids);

        CallTreeRows rows = CallTreeRows.of(root, CallTreeRows.MAX_ROWS);

        assertThat(CallTreeRows.MAX_ROWS).isEqualTo(20_000);
        assertThat(rows.rows()).hasSize(20_000);
        assertThat(rows.more()).isEqualTo(5_000);
    }

    @Test
    void aVeryDeepTreeDoesNotOverflowTheStack() {
        MethodCall node = call("leaf()", 1);
        for (int i = 0; i < 50_000; i++) {
            node = call("n" + i + "()", 2 + i, node);
        }

        CallTreeRows rows = CallTreeRows.of(node, 100_000);

        assertThat(rows.rows()).hasSize(50_001);
        assertThat(rows.rows().get(50_000).depth()).isEqualTo(50_000);
    }

    private static String pctText(long rootNs, long childNs) {
        return CallTreeRows.of(call("root()", rootNs, call("c()", childNs)), 10).rows().get(1).pctText();
    }

    private static Heat heat(double pct) {
        long child = Math.round(pct * 10_000); // of a root of 1_000_000 ns
        return CallTreeRows.of(call("root()", 1_000_000, call("c()", child)), 10).rows().get(1).heat();
    }
}
