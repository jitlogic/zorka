/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.AgentResources;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** The embedded {@code .ztx} files are read through {@link AgentResources}. */
public class ZtxResourcesUnitTest {

    private static final String ZTX = "/com/jitlogic/zorka/ztx/";

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @After
    public void restoreDefault() {
        AgentResources.setSource(null);
    }

    private ZtxMatcherSet matcherSet() {
        File dir = new File(tmp.getRoot(), "tuner");
        return new ZtxMatcherSet(dir, new File(dir, "_log.ztx"), new SymbolRegistry(), true, true);
    }

    private static boolean traced(ZtxMatcherSet zms, String className, String method, String signature) {
        assertTrue(zms.classMatch(className)); // loads the .ztx file of the package
        return zms.methodMatch(className, null, null, null, 1, method, signature, null);
    }

    @Test
    public void theListAndItsFilesComeFromTheSourceThatIsSet() {
        Map<String, String> files = new HashMap<String, String>();
        files.put(ZTX + "pkgs.lst", "com.example.res.ztx\n");
        files.put(ZTX + "com.example.res.ztx", "com.example.res|Some|excluded|()V\n");
        AgentResources.setSource(path -> files.containsKey(path)
            ? new ByteArrayInputStream(files.get(path).getBytes()) : null);

        ZtxMatcherSet zms = matcherSet();

        assertFalse(traced(zms, "com.example.res.Some", "excluded", "()V"));
        assertTrue(traced(zms, "com.example.res.Some", "other", "()V"));
        assertTrue("the bundled list is not read",
            traced(zms, "org.springframework.aop.TrueClassFilter", "matches", "(Ljava/lang/Class;)Z"));
    }

    @Test
    public void nullRestoresTheBundledFiles() {
        AgentResources.setSource(path -> null);
        AgentResources.setSource(null);

        assertFalse(traced(matcherSet(), "org.springframework.aop.TrueClassFilter", "matches",
            "(Ljava/lang/Class;)Z"));
    }
}
