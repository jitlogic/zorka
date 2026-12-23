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

package com.jitlogic.zorka.common.tracedata;

import com.jitlogic.zorka.common.util.ThrowableUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * Says whose message must not be recorded: an exception whose class name starts with one of the configured prefixes
 * or that is marked ({@link #orIf}), and any exception that has such a one among its causes, as wrappers repeat the
 * message. Immutable.
 */
public final class ExceptionMessageRule {

    /** Hides nothing. */
    public static final ExceptionMessageRule NONE = new ExceptionMessageRule(Collections.<String>emptyList());

    /** Longest chain of causes looked at, the exception itself included: a chain may never end. */
    private static final int MAX_CAUSES = 32;

    private final String[] prefixes;
    /** Says which exception objects are marked, or null. */
    private final Predicate<Throwable> marked;

    /** @param prefixes class name prefixes; blank ones are skipped, as they would match every class */
    public ExceptionMessageRule(List<String> prefixes) {
        List<String> ret = new ArrayList<String>(prefixes.size());
        for (String prefix : prefixes) {
            if (prefix != null && !prefix.trim().isEmpty()) {
                ret.add(prefix.trim());
            }
        }
        this.prefixes = ret.toArray(new String[0]);
        this.marked = null;
    }

    private ExceptionMessageRule(String[] prefixes, Predicate<Throwable> marked) {
        this.prefixes = prefixes;
        this.marked = marked;
    }

    /**
     * @param also says which exception objects are marked, whatever their class; it must not throw
     * @return a rule that hides what this one does, and every marked exception
     */
    public ExceptionMessageRule orIf(Predicate<Throwable> also) {
        return new ExceptionMessageRule(prefixes, marked == null ? also : marked.or(also));
    }

    /** @return true when the message of {@code t} must not be recorded; never throws */
    public boolean hides(Throwable t) {
        if (prefixes.length == 0 && marked == null) {
            return false;
        }
        for (int i = 0; t != null && i < MAX_CAUSES; i++, t = ThrowableUtil.cause(t)) {
            if (marked != null && marked.test(t)) {
                return true;
            }
            String name = t.getClass().getName();
            for (String prefix : prefixes) {
                if (name.startsWith(prefix)) {
                    return true;
                }
            }
        }
        return false;
    }
}
