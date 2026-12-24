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
package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.TemplateSlot;

import java.util.Map;

import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.THIS;

/**
 * The operation of Spring Data Couchbase: the name of the {@code Executable<Op>Support} class of the outermost call,
 * kept in a {@link TemplateSlot} while the thread is inside it.
 */
final class TemplateOperation {

    /** Record field of the operation, for {@code spring.data.operation}. */
    static final String FIELD = "TEMPLATE_OPERATION";

    private static final String PREFIX = "Executable";
    private static final String SUFFIX = "Support";

    private final TemplateSlot current = new TemplateSlot();

    /** Operation by class of the call's object, computed once per class. */
    private final ClassValue<String> names = new ClassValue<String>() {
        @Override
        protected String computeValue(Class<?> type) {
            return operation(type.getName());
        }
    };

    /** @return {@code findById} for {@code ...$ExecutableFindByIdSupport}, null for a name of another form */
    private static String operation(String className) {
        String s = className.substring(className.lastIndexOf('$') + 1);
        if (!s.startsWith(PREFIX) || !s.endsWith(SUFFIX) || s.length() <= PREFIX.length() + SUFFIX.length()) {
            return null;
        }
        s = s.substring(PREFIX.length(), s.length() - SUFFIX.length());
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    final SpyProcessor enter = this::enter;
    final SpyProcessor exit = current.leave();
    /** {@code CB_SEND}: the operation into {@link #FIELD}. */
    final SpyProcessor read = this::read;

    private Map<String, Object> enter(Map<String, Object> rec) {
        Object support = rec.get(THIS);
        if (support != null) {
            current.set(names.get(support.getClass()));
        }
        return rec;
    }

    private Map<String, Object> read(Map<String, Object> rec) {
        rec.put(FIELD, current.get());
        return rec;
    }
}
