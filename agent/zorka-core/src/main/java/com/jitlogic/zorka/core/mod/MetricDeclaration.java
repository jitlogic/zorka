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
package com.jitlogic.zorka.core.mod;

import com.jitlogic.zorka.core.metrics.MetricDefinition;

/** A metric a Module declared (and got, not an inert handle): its definition and the Probe Group it was declared under. */
public final class MetricDeclaration {

    private final MetricDefinition definition;
    private final String group;

    MetricDeclaration(MetricDefinition definition, String group) {
        this.definition = definition;
        this.group = group;
    }

    public MetricDefinition definition() {
        return definition;
    }

    /** @return name of the Probe Group, or null for a declaration through {@code ModuleContext.metrics()} */
    public String group() {
        return group;
    }
}
