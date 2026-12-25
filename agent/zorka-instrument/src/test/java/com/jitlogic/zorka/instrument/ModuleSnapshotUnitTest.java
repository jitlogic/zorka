package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

/** How a golden file is compared with the lines an update would write. */
public class ModuleSnapshotUnitTest {

    @Test
    public void aFileWithTheWrittenLinesHasNoDifference() {
        assertEquals(Collections.<String>emptyList(), ModuleSnapshot.goldenDiff(
            Arrays.asList("prop a = b", "group x", "sdef y"), Arrays.asList("prop a = b", "group x", "sdef y")));
    }

    @Test
    public void otherContentIsReportedLineByLine() {
        assertEquals(Arrays.asList("- sdef old", "- sdef twice", "+ sdef new"), ModuleSnapshot.goldenDiff(
            Arrays.asList("sdef old", "sdef twice", "sdef twice"), Arrays.asList("sdef new", "sdef twice")));
    }

    @Test
    public void theSameLinesInAnotherOrderNameTheFirstLineOutOfPlace() {
        assertEquals(Collections.singletonList("only the order differs from what an update writes, first at line 2: "
                + "sdef c (run the test with -Dmodules.golden.update=true)"),
            ModuleSnapshot.goldenDiff(
                Arrays.asList("sdef a", "sdef c", "sdef b"), Arrays.asList("sdef a", "sdef b", "sdef c")));
    }
}
