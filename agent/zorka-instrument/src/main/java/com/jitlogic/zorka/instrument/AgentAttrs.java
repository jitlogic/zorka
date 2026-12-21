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
package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Puts each agent attribute on the Async Span of {@code key}. One processor, so that the Module's shape does not
 * depend on the host's name or the process id.
 */
public final class AgentAttrs implements SpyProcessor {

    private final List<SpyProcessor> chain = new ArrayList<SpyProcessor>();

    public AgentAttrs(Spy spy, Tracer tracer, String key, Map<String, String> attrs) {
        for (Map.Entry<String, String> e : new TreeMap<String, String>(attrs).entrySet()) {
            if (e.getValue() != null) {
                String field = "AGENT." + e.getKey();
                chain.add(spy.put(field, e.getValue()));
                chain.add(tracer.asyncAttr(key, e.getKey(), field));
            }
        }
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Map<String, Object> r = record;
        for (SpyProcessor p : chain) {
            r = p.process(r);
            if (r == null) {
                return null;
            }
        }
        return r;
    }
}
