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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.StringMatcher;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Copies name/value entries of an application object into attributes, as an {@link AttrCopy} describes. All access
 * to the object goes through {@link Dyn}. One algorithm serves every shape: values are collected per name in
 * encounter order (repeated names append), then emitted by the value mode.
 *
 * <p>Never throws: when anything fails while reading the object, nothing is emitted for that record and one
 * warning per processor is logged. A {@link StackOverflowError} raised by application code (a recursive
 * {@code toString()} of a name or value, for example) counts as such a failure. Other {@link Error}s, such as
 * {@link OutOfMemoryError}, propagate.</p>
 */
public class AttrCopyProcessor implements SpyProcessor {

    private static final Logger log = LoggerFactory.getLogger(AttrCopyProcessor.class);

    /** A {@code byte[]} value is rendered as hex of at most this many bytes. */
    private static final int MAX_BYTES = 64;

    private final AttrCopy spec;
    private final Dyn dyn;
    private final BiConsumer<String, Object> attrSink;

    private final StringMatcher matcher;
    private final String[] path;

    private volatile boolean warned;

    /**
     * @param spec     what to copy
     * @param dyn      access to application objects
     * @param attrSink receives attribute name and value
     */
    public AttrCopyProcessor(AttrCopy spec, Dyn dyn, BiConsumer<String, Object> attrSink) {
        this.spec = spec;
        this.dyn = dyn;
        this.attrSink = attrSink;
        this.matcher = new StringMatcher(spec.getIncludes(), spec.getExcludes(), spec.isIgnoreCase());
        this.path = spec.getPath();
    }

    @Override
    public Map<String, Object> process(Map<String, Object> rec) {
        try {
            Object obj = dyn.get(rec.get(spec.getSrc()), path);
            if (obj != null) {
                emit(rec, collect(obj));
            }
        } catch (Exception | LinkageError | StackOverflowError e) {
            if (!warned) {
                warned = true;
                log.warn("Cannot copy attributes of " + spec.getSrc() + ": " + ThrowableUtil.text(e));
            }
        }
        return rec;
    }

    // ---- collect ----------------------------------------------------------------------------------------------

    private Map<String, List<String>> collect(Object obj) {
        Map<String, List<String>> entries = new LinkedHashMap<String, List<String>>();
        switch (spec.getShape()) {
            case MAP:
                if (obj instanceof Map) {
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) obj).entrySet()) {
                        add(entries, e.getKey(), e.getValue());
                    }
                }
                break;
            case PAIRS:
                Iterable<?> elements = obj instanceof Map ? ((Map<?, ?>) obj).values() : dyn.each(obj);
                for (Object e : elements) {
                    add(entries, dyn.get(e, "name"), dyn.get(e, "value"));
                }
                break;
            default:
                for (Object name : dyn.each(dyn.get(obj, spec.getNamesAttr()))) {
                    add(entries, name, dyn.call(obj, spec.getValuesMethod(), name));
                }
        }
        return entries;
    }

    /** A null name or value is skipped; a multi-value makes the entry even when empty. */
    private void add(Map<String, List<String>> entries, Object name, Object value) {
        if (name == null || value == null) {
            return;
        }
        String n = String.valueOf(name);
        List<String> values = entries.get(n);
        if (values == null) {
            values = new ArrayList<String>();
            entries.put(n, values);
        }
        if (isMulti(value)) {
            for (Object v : dyn.each(value)) {
                if (v != null) {
                    values.add(render(v));
                }
            }
        } else {
            values.add(render(value));
        }
    }

    /** A {@code byte[]} is lower-case hex of its first {@value #MAX_BYTES} bytes, "..." appended when longer. */
    private static String render(Object v) {
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            String hex = ZorkaUtil.hex(Arrays.copyOf(b, Math.min(b.length, MAX_BYTES)));
            return b.length > MAX_BYTES ? hex + "..." : hex;
        }
        return String.valueOf(v);
    }

    private static boolean isMulti(Object v) {
        if (v instanceof byte[]) {
            return false;
        }
        return v instanceof Iterable || v instanceof java.util.Iterator || v instanceof java.util.Enumeration
                || v.getClass().isArray();
    }

    // ---- emit -------------------------------------------------------------------------------------------------

    private void emit(Map<String, Object> rec, Map<String, List<String>> entries) {
        StringBuilder query = spec.getQueryKey() != null ? new StringBuilder() : null;

        for (Map.Entry<String, List<String>> e : entries.entrySet()) {
            String name = e.getKey();
            List<String> values = e.getValue();

            if (spec.isCtxHeaders() && !values.isEmpty()) {
                String lname = name.toLowerCase(Locale.ROOT);
                if (TracerLib.CTX_HEADERS.contains(lname) || lname.startsWith(TracerLib.DH_UBER_CTX)) {
                    rec.put(lname, values.get(0));
                }
            }

            if (!matcher.matches(name)) {
                continue;
            }

            String first = values.isEmpty() ? "" : truncate(values.get(0));
            String attr = spec.isLowerCase() ? name.toLowerCase(Locale.ROOT) : name;
            switch (spec.getMode()) {
                case FIRST:
                    attrSink.accept(spec.getPrefix() + attr, first);
                    break;
                case FIRST_INDEXED:
                    if (!values.isEmpty()) {
                        attrSink.accept(spec.getPrefix() + attr + ".0", first);
                    }
                    break;
                default:
                    for (int i = 0; i < values.size(); i++) {
                        attrSink.accept(spec.getPrefix() + attr + "." + i, i == 0 ? first : truncate(values.get(i)));
                    }
            }

            if (query != null) {
                query.append(query.length() == 0 ? '?' : '&').append(name).append('=').append(first);
            }
        }

        if (query != null) {
            rec.put(spec.getQueryKey(), query.toString());
        }
    }

    private String truncate(String v) {
        int max = spec.getMaxLen();
        return max > 0 && v.length() > max ? v.substring(0, max) : v;
    }
}
