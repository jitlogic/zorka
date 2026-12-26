/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.test.spy.support.TestSpyTransformer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStream;
import java.util.Properties;

import static org.junit.Assert.*;

/** Where {@code spy.dump} writes the classes it matches. */
public class SpyDumpDirUnitTest extends ZorkaFixture {

    private static final String NAME = "com/jitlogic/zorka/core/test/spy/support/TestClass1";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** Transforms a class that {@code spy.dump} matches, as an agent with the given settings. */
    private void transform(String... kv) throws Exception {
        Properties props = new Properties();
        props.setProperty("spy.dump", "com.jitlogic.zorka.core.test.**");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        ZorkaConfig cfg = new AgentConfig(props);
        TestSpyTransformer transformer = new TestSpyTransformer(agentInstance.getSymbolRegistry(),
                agentInstance.getTracer(), cfg, agentInstance.getRetransformer());

        byte[] bytes = new byte[65536];
        int length = 0;
        try (InputStream is = getClass().getResourceAsStream("/" + NAME + ".class")) {
            for (int n = is.read(bytes); n > 0; n = is.read(bytes, length, bytes.length - length)) {
                length += n;
            }
        }
        transformer.transform(getClass().getClassLoader(), NAME, null, null, java.util.Arrays.copyOf(bytes, length));
    }

    @Test
    public void withAHomeDirectoryTheDumpGoesThereWhateverSpyDumpDirSays() throws Exception {
        File other = new File(tmp.getRoot(), "other");

        transform("zorka.home.dir", tmpDir, "spy.dump.dir", other.getPath());

        assertTrue(new File(tmpDir, "dump/in/" + NAME + ".class").isFile());
        assertFalse(other.exists());
    }

    @Test
    public void withoutAHomeDirectoryTheDumpGoesToSpyDumpDir() throws Exception {
        File dir = new File(tmp.getRoot(), "dumped");

        transform("spy.dump.dir", dir.getPath());

        assertTrue(new File(dir, "in/" + NAME + ".class").isFile());
        assertTrue(new File(dir, "out/" + NAME + ".class").isFile());
    }

    @Test
    public void withoutAnyDirectoryNothingIsDumped() throws Exception {
        File cwdDump = new File("dump");
        assertFalse(cwdDump.getAbsolutePath(), cwdDump.exists());
        for (String dirValue : new String[]{null, ""}) {
            long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

            transform(dirValue == null ? new String[0] : new String[]{"spy.dump.dir", dirValue});

            assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
            assertFalse(cwdDump.exists());
        }
    }
}
