/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.core.metrics;

import java.util.Collections;
import java.util.List;

/** Where the rows of the subscribers of {@link MetricSubscriptions} come from. */
public interface MetricRowSource {

    /** Never has a row. */
    MetricRowSource NONE = () -> Collections::emptyList;

    /** @return a new view, for one subscriber: it keeps what that subscriber was given */
    View open();

    /** What one subscriber was given. */
    interface View {

        /**
         * @return the rows (see {@link MetricRow}) since the last call, removals first; the first call gives all. Empty
         *         without a change, never null
         */
        List<Object[]> changes();
    }
}
