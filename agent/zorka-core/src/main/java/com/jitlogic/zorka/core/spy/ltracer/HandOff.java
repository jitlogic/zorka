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

package com.jitlogic.zorka.core.spy.ltracer;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceGroup;

/**
 * A context hand-off bound to a key at a submit point: the context of the Span that handed the work off and the
 * group of its trace. Every {@code resume} on the key makes a child Span of it. Never refers to its key.
 */
public final class HandOff extends AsyncTable.Entry {

    private final DTraceContext context;
    private final TraceGroup group;

    public HandOff(DTraceContext context, TraceGroup group) {
        this.context = context;
        this.group = group;
    }

    /** @return context of the Span that handed the work off: the parent of resumed Spans */
    public DTraceContext getContext() {
        return context;
    }

    /** @return the group resumed Spans join as members */
    public TraceGroup getGroup() {
        return group;
    }
}
