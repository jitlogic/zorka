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

/**
 * Receivers and interfaces of the glue tests. Receivers are public (glue binds only public classes); the
 * non-public ones are reached through public supertypes.
 */
public final class GlueFixtures {

    private GlueFixtures() {
    }

    public interface Named {
        String name();
    }

    public interface Adder {
        int add(int a, int b);
    }

    public interface PickString {
        String pick(String s);
    }

    public interface PickInteger {
        String pick(Integer i);
    }

    public interface PickObject {
        String pick(Object o);
    }

    public interface Failing {
        String boom();

        int count();
    }

    public interface ListView {
        int size();

        Object get(int i);
    }

    /** Overloads of {@code pick}: the exact descriptor wins. */
    public static class Overloads {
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
    }

    public static class PlainNamed implements Named {
        public String name() {
            return "plain";
        }
    }

    public static class Thrower {
        public String boom() {
            throw new IllegalStateException("boom");
        }

        public int count() {
            throw new IllegalStateException("count");
        }
    }

    /** {@code getMessage} throws, so {@code toString} does too: the exception cannot be printed. */
    public static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    /** A {@link Failing} receiver whose exceptions cannot be printed. */
    public static class HostileThrower {
        public String boom() {
            throw new Hostile();
        }

        public int count() {
            throw new Hostile();
        }
    }

    public static class PublicBase {
        public String name() {
            return "base";
        }
    }

    /** Non-public class, method inherited from a public superclass. */
    static class HiddenChild extends PublicBase {
    }

    /** Non-public class, method of a public interface. */
    static class HiddenImpl implements Named {
        public String name() {
            return "hidden";
        }
    }

    /** An application type: not allowed in an interface signature, so only the receivers use it. */
    public static class AppType {
        public final String name;

        public AppType(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }
    }

    public static class Dog {
        public String name() {
            return "rex";
        }
    }

    public interface Pet {
        String name();
    }

    /** Every conversion once; the receiver is {@link ConvReceiver}. */
    public interface Converted {
        int inc(int x);

        int nothing();

        boolean noBool();

        int twice(Integer x);

        String upper(Object o);

        String nameOf(Object o);

        Object make();

        void touch();

        Pet pet();

        Pet noPet();

        CharSequence text();

        double scale(Double d, long l);

        long big(long a, int b);

        boolean negate(boolean b);

        Object boxed();

        void swallowLong();
    }

    public static class ConvReceiver {
        public int touched;

        public Integer inc(Integer i) {
            return i + 1;
        }

        public Integer nothing() {
            return null;
        }

        public Boolean noBool() {
            return null;
        }

        public int twice(int x) {
            return x * 2;
        }

        public String upper(String s) {
            return s.toUpperCase();
        }

        public String nameOf(AppType a) {
            return a.name;
        }

        public AppType make() {
            return new AppType("made");
        }

        public int touch() {
            return ++touched;
        }

        public Dog pet() {
            return new Dog();
        }

        public Dog noPet() {
            return null;
        }

        public Object text() {
            return "text";
        }

        public double scale(double d, long l) {
            return d * l;
        }

        public long big(long a, int b) {
            return a + b;
        }

        public boolean negate(boolean b) {
            return !b;
        }

        public int boxed() {
            return 7;
        }

        public long swallowLong() {
            return 5L;
        }
    }

    /** Neither overload is better for an {@code Object} parameter. */
    public static class TwoOverloads {
        public String over(String s) {
            return "S" + s;
        }

        public String over(Integer i) {
            return "I" + i;
        }
    }

    public interface Reflective {
        String over(Object o);

        String missing();

        int missingInt();
    }

    public interface Wrongly {
        String over(Object o);
    }

    /** Declares {@code wrap(Object)}, the method {@code GlueFactory} used to put on every glue class. */
    public interface Wrapper {
        Object wrap(Object o);
    }

    public static class Boxer {
        public Object wrap(Object o) {
            return "[" + o + "]";
        }
    }

    /** Has the {@code greet} of the Extension-like interface {@code ext.Greeter}. */
    public static class Greets {
        public String greet(String who) {
            return "hello " + who;
        }
    }

    /** Covariant override of a JDK method: the compiler adds a bridge {@code Object get()} next to {@code String get()}. */
    public static class CovariantSupplier implements java.util.function.Supplier<String> {
        public int calls;

        @Override
        public String get() {
            calls++;
            return "cov";
        }
    }

    public interface CharSequenceGet {
        CharSequence get();
    }

    public interface VoidGet {
        void get();
    }

    public static Object hiddenChild() {
        return new HiddenChild();
    }

    public static Object hiddenImpl() {
        return new HiddenImpl();
    }
}
