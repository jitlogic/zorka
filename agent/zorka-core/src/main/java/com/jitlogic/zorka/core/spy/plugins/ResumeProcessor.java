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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/**
 * First processor at entry of the receiving method: resumes the context bound to the object in a record field as a
 * child Span of the given Trace Type, ended when the method returns. Never wraps or replaces anything.
 */
public class ResumeProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String keyField;
    private final String traceType;
    /** The Trace Type has {@code ${...}} references to record fields (substituted per call); most do not. */
    private final boolean substitute;
    /** The compiled Trace Type when it has references, else null. */
    private final RecordTemplate template;
    /** Attribute for the time since the hand-off, null for none. */
    private final String waitAttr;
    /** A hand-off is removed when it is resumed. */
    private final boolean once;

    public ResumeProcessor(TracerLib tracerLib, String keyField, String traceType) {
        this(tracerLib, keyField, traceType, null, false);
    }

    public ResumeProcessor(TracerLib tracerLib, String keyField, String traceType, String waitAttr, boolean once) {
        this.tracerLib = tracerLib;
        this.keyField = keyField;
        this.traceType = traceType;
        this.substitute = traceType != null && traceType.contains("${");
        this.template = substitute ? RecordTemplate.of(traceType) : null;
        this.waitAttr = waitAttr;
        this.once = once;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            tracerLib.resumeContext(key, substitute ? template.render(record) : traceType, waitAttr, once);
        }
        return record;
    }
}
