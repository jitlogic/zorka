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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.agent;

import org.junit.Test;

import java.io.File;
import java.util.List;
import java.util.jar.JarFile;

import static org.junit.Assert.*;

/** The packaged (relocated) agent jar has no method reference of the wrong kind. */
public class AgentJarScanIT {

    static File agentJar() {
        String path = System.getProperty("agent.jar");
        assertNotNull("system property agent.jar is not set", path);
        File jar = new File(path);
        assertTrue("agent jar not found: " + jar, jar.isFile());
        return jar;
    }

    @Test
    public void testNoMethodrefOfWrongKind() throws Exception {
        File jar = agentJar();
        try (JarFile jf = new JarFile(jar)) {
            assertNotNull("not the agent jar: " + jar, jf.getEntry("com/jitlogic/zorka/api/ModuleCatalog.class"));
        }
        List<String> violations = AgentJarScan.violations(jar);
        assertTrue("Methodref/InterfaceMethodref of a member disagrees with its owner in " + jar
                + " (an old ASM in the relocation tool drops the interface flag of MethodHandles; use a named class instead of a"
                + " lambda or method reference in an interface):\n" + String.join("\n", violations),
                violations.isEmpty());
    }
}
