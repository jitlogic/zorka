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

/** A gauge set a Module declared (not an inert one): Zabbix family, instance label and Probe Group. */
public final class GaugeSetDeclaration {

    private final String family;
    private final String instanceLabel;
    private final String group;

    GaugeSetDeclaration(String family, String instanceLabel, String group) {
        this.family = family;
        this.instanceLabel = instanceLabel;
        this.group = group;
    }

    /** @return the Zabbix family, or null for none */
    public String family() {
        return family;
    }

    public String instanceLabel() {
        return instanceLabel;
    }

    /** @return name of the Probe Group, or null for a declaration through {@code ModuleContext.metrics()} */
    public String group() {
        return group;
    }
}
