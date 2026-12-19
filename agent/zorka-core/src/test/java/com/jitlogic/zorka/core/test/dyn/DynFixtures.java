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

package com.jitlogic.zorka.core.test.dyn;

import java.util.ArrayList;
import java.util.List;

/**
 * Receivers and interfaces of the Dyn tests. The classes are package-private: the code under test lives in
 * another package and must go through public supertypes or make members accessible.
 */
public final class DynFixtures {

    private DynFixtures() {
    }

    public interface Named {
        String getName();
    }

    public interface Pet {
        String name();
    }

    /** Application-side interface (a "local interface" for the tests): primitive, JDK and local types only. */
    public interface Person {
        String name();

        int age();

        boolean adult();

        long id();

        Pet pet();

        String greet(String who, int times);

        void touch();
    }

    /** An application type in a signature: not allowed in {@code as}. */
    public interface ByParam {
        void take(Owner owner);
    }

    public interface ByReturn {
        Owner owner();
    }

    interface Hidden {
        String name();
    }

    public static Class<?> hiddenInterface() {
        return Hidden.class;
    }

    public static Object plainObject() {
        return new Plain();
    }
}

class Plain {
}

class Impl implements DynFixtures.Named {

    public String getName() {
        return "impl";
    }

    private String secret() {
        return "hidden-" + getName();
    }

    String packagePrivate(String s) {
        return "pp-" + s;
    }

    public String pick(String s) {
        return "S";
    }

    public String pick(Integer i) {
        return "I";
    }

    public String pick(Object o) {
        return "O";
    }

    public int add(int a, int b) {
        return a + b;
    }

    public Integer inc(Integer i) {
        return i + 1;
    }

    public boolean flag(boolean b) {
        return !b;
    }

    public String scale(long n) {
        return "L" + n;
    }

    public String nullable(String s) {
        return s == null ? "null" : s;
    }

    public String boom() {
        throw new IllegalStateException("boom");
    }

    public String checked() throws java.io.IOException {
        throw new java.io.IOException("checked");
    }

    public String fatal() {
        throw new AssertionError("fatal");
    }

    public String same() {
        return "same";
    }

    public static String stat() {
        return "static";
    }
}

class SuperWithSecret {
    private String secret = "top";

    protected int visible = 5;
}

class SubOfSecret extends SuperWithSecret {
    private String own = "own";
}

class Owner {

    int touched;

    String name;

    Owner(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public Object pet() {
        return new Dog();
    }

    public String greet(String who, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append("hi ").append(who).append(';');
        }
        return sb.toString();
    }

    public void touch() {
        touched++;
    }

    public long id() {
        return 42L;
    }
}

class Dog {
    public String name() {
        return "rex";
    }
}

class Bean {
    private final String title = "T";

    public String getTitle() {
        return title;
    }

    public boolean isOk() {
        return true;
    }

    public List<String> getItems() {
        List<String> l = new ArrayList<String>();
        l.add("x");
        l.add("y");
        return l;
    }
}
