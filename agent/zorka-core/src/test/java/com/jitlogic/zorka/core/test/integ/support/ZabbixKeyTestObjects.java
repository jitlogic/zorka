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

package com.jitlogic.zorka.core.test.integ.support;

import com.jitlogic.zorka.api.ZabbixKey;

/** Plain objects with annotated methods for Zabbix Key tests. */
public class ZabbixKeyTestObjects {

    /** Not a public class: keys must still be callable. */
    static class Hidden {
        @ZabbixKey("hidden.key")
        public String key() {
            return "hidden";
        }
    }

    public static Object hidden() {
        return new Hidden();
    }

    public static class Sample {

        public String notAKey() {
            return "no";
        }

        @ZabbixKey("t.none")
        public String none() {
            return "none";
        }

        @ZabbixKey("t.str")
        public String str(String s) {
            return "str:" + s;
        }

        @ZabbixKey("t.two")
        public String two(String a, int b) {
            return a + "/" + b;
        }

        @ZabbixKey("t.ints")
        public String ints(int i, long l, double d) {
            return i + "/" + l + "/" + d;
        }

        @ZabbixKey("t.boxed")
        public String boxed(Integer i, Long l, Double d, Boolean b) {
            return i + "/" + l + "/" + d + "/" + b;
        }

        @ZabbixKey("t.bool")
        public String bool(boolean b) {
            return "bool:" + b;
        }

        @ZabbixKey("t.obj")
        public String obj(Object o) {
            return o.getClass().getSimpleName() + ":" + o;
        }

        @ZabbixKey("t.strs")
        public String strs(String first, String... rest) {
            return first + java.util.Arrays.asList(rest);
        }

        @ZabbixKey("t.objs")
        public String objs(Object... all) {
            StringBuilder sb = new StringBuilder();
            for (Object o : all) {
                sb.append(o.getClass().getSimpleName()).append(':').append(o).append(' ');
            }
            return sb.toString().trim();
        }

        @ZabbixKey("t.null")
        public Object nul() {
            return null;
        }

        @ZabbixKey("t.fail")
        public String fail() {
            throw new IllegalStateException("boom");
        }

        @ZabbixKey("t.slow")
        public String slow() throws Exception {
            Thread.sleep(2000);
            return "slow";
        }
    }

    /** Overrides an annotated method: the key is registered once, from the subclass. */
    public static class Sub extends Sample {
        @Override
        @ZabbixKey("t.none")
        public String none() {
            return "sub-none";
        }

        @ZabbixKey("t.extra")
        public String extra() {
            return "extra";
        }
    }

    /** Every method is rejected, except {@code good}. */
    public static class Bad {

        @ZabbixKey("bad.private")
        String packagePrivate() {
            return "x";
        }

        @ZabbixKey("bad.static")
        public static String stat() {
            return "x";
        }

        @ZabbixKey("bad.void")
        public void nothing() {
        }

        @ZabbixKey("bad.param")
        public String param(java.util.List<String> l) {
            return "x";
        }

        @ZabbixKey("bad.array")
        public String array(String[] arr) {
            return "x";
        }

        @ZabbixKey("bad.dup")
        public String dup1() {
            return "1";
        }

        @ZabbixKey("bad.dup")
        public String dup2(int i) {
            return "2";
        }

        @ZabbixKey("good")
        public String good() {
            return "good";
        }
    }

    /** Tries to take a name of {@link Sample}. */
    public static class Clash {
        @ZabbixKey("t.none")
        public String none() {
            return "clash";
        }
    }
}
