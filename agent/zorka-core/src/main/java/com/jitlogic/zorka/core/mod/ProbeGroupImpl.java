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

import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.SpyDefinition;

import java.util.regex.Pattern;

/**
 * A Probe Group as seen by the Module that declared it. Groups of the same name in different Modules have the same
 * key and so the same state; the kind (optional or not) of a name is fixed per {@link ModuleRegistry}.
 */
public class ProbeGroupImpl implements ProbeGroup {

    private static final Pattern NAME = Pattern.compile("[a-z0-9]+([._-][a-z0-9]+)*");

    private final ModuleContextImpl ctx;
    private final String name;
    private final boolean optional;
    private final Metrics metrics;

    ProbeGroupImpl(ModuleContextImpl ctx, String name, boolean optional) {
        this.ctx = ctx;
        this.name = name;
        this.optional = optional;
        this.metrics = new SlotMetrics(ctx.registry(), ctx.slot(), this);
    }

    /** @throws IllegalArgumentException when the name is not a valid group name */
    static void checkName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid Probe Group name '" + name
                    + "': expected lower case letters and digits separated by '.', '_' or '-'.");
        }
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean optional() {
        return optional;
    }

    @Override
    public boolean enabled() {
        return ctx.config().bool(name + ".instrument",
                !optional || ctx.config().bool("instrument.optional", false));
    }

    @Override
    public void add(SpyDefinition... sdefs) {
        SpyDefinition[] out = new SpyDefinition[sdefs.length];
        for (int i = 0; i < sdefs.length; i++) {
            SpyDefinition sdef = sdefs[i];
            if (sdef instanceof com.jitlogic.zorka.core.spy.SpyDefinition) {
                com.jitlogic.zorka.core.spy.SpyDefinition core = (com.jitlogic.zorka.core.spy.SpyDefinition) sdef;
                String other = core.getGroup();
                if (other != null && !other.equals(name)) {
                    throw new IllegalArgumentException("Spy definition " + core.getName()
                            + " belongs to Probe Group '" + other + "': cannot add it to '" + name + "'.");
                }
                out[i] = core.withGroup(name, optional);
            } else {
                out[i] = sdef;
            }
        }
        if (!enabled()) {
            ModuleLog log = ctx.log();
            if (log.isDebugEnabled()) {
                log.debug("Probe Group {} is off: not registering {} spy definition(s).", name, sdefs.length);
            }
            return;
        }
        ctx.spy().add(out);
    }

    @Override
    public Metrics metrics() {
        return metrics;
    }

    @Override
    public String toString() {
        return name;
    }
}
