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

package com.jitlogic.zorka.common.util;

import java.io.InputStream;
import java.util.function.Function;

/**
 * Opens the Agent's own resources: bundled configuration and tracer exclusions. By default they are read through this
 * class; an entry whose jar cannot be searched that way sets another source before it builds the configuration.
 */
public final class AgentResources {

    private static final Function<String, InputStream> DEFAULT = AgentResources.class::getResourceAsStream;

    private static volatile Function<String, InputStream> source = DEFAULT;

    private AgentResources() {
    }

    /**
     * @param path absolute path in the Agent's jar, with a leading {@code /}
     * @return the resource, to be closed by the caller; null when it is missing
     */
    public static InputStream open(String path) {
        return source.apply(path);
    }

    /**
     * @param newSource gets the paths of {@link #open} and returns null for a missing resource; null restores the default
     */
    public static void setSource(Function<String, InputStream> newSource) {
        source = newSource != null ? newSource : DEFAULT;
    }
}
