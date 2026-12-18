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
package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** The filter formatter of {@code LDAP_SEARCH_ATTRS}: the formatted filter becomes the attribute {@code db.statement}. */
public class LdapModuleUnitTest {

    private final Map<String, Object> attrs = new HashMap<String, Object>();

    private final Tracer tracer = (Tracer) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{Tracer.class}, (proxy, method, args) -> {
            if ("newAttr".equals(method.getName())) {
                attrs.put((String) args[0], args[1]);
                return null;
            }
            throw new UnsupportedOperationException(method.getName());
        });

    private Map<String, Object> record(String filter, Object... args) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("FILTER", filter);
        rec.put("ARGS", args);
        return rec;
    }

    @Test
    public void filterWithArgumentsIsFormattedIntoDbStatement() {
        SpyProcessor formatter = LdapModule.argsFormatter(tracer);
        Map<String, Object> rec = record("(cn={0})", "joe");
        assertSame(rec, formatter.process(rec));
        assertEquals("(cn=joe)", attrs.get("db.statement"));
        assertEquals(1, attrs.size()); // no FILTER attribute any more
    }

    @Test
    public void brokenFilterPatternIsRecordedWithItsArguments() {
        LdapModule.argsFormatter(tracer).process(record("(cn={0)", "joe"));
        assertEquals("<err> '(cn={0)' [joe, ]", attrs.get("db.statement"));
        assertEquals(1, attrs.size());
    }

    @Test
    public void missingArgumentsDoNotFail() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("FILTER", "(cn=x)");
        assertSame(rec, LdapModule.argsFormatter(tracer).process(rec));
        assertEquals("(cn=x)", attrs.get("db.statement"));

        Map<String, Object> broken = new HashMap<String, Object>();
        broken.put("FILTER", "(cn={0)");
        LdapModule.argsFormatter(tracer).process(broken);
        assertEquals("<err> '(cn={0)' []", attrs.get("db.statement"));
    }
}
