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

package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.AgentResources;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.Assert.*;

/** Where the Agent's own resources come from: the class path unless a source is set. */
public class AgentResourcesUnitTest {

    private static final String CLASS_FILE = "/com/jitlogic/zorka/common/util/AgentResources.class";

    @After
    public void restoreDefault() {
        AgentResources.setSource(null);
    }

    private static boolean found(String path) throws IOException {
        try (InputStream is = AgentResources.open(path)) {
            return is != null;
        }
    }

    @Test
    public void theDefaultFindsAResourceByAbsolutePath() throws IOException {
        assertTrue(found(CLASS_FILE));
        assertFalse(found("/no/such/resource.txt"));
    }

    @Test
    public void defaultPropertiesComeFromTheSourceThatIsSet() throws IOException {
        AgentResources.setSource(path -> "/some/defaults.properties".equals(path)
            ? new ByteArrayInputStream("some.key=from the source".getBytes()) : null);

        assertEquals("from the source",
            ZorkaConfig.defaultProperties("/some/defaults.properties").getProperty("some.key"));
        assertFalse("the source replaces the default", found(CLASS_FILE));
    }

    @Test
    public void nullRestoresTheDefault() throws IOException {
        AgentResources.setSource(path -> null);
        AgentResources.setSource(null);

        assertTrue(found(CLASS_FILE));
    }
}
