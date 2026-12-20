package io.grpc;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fake of {@code io.grpc.Metadata}: {@code put} appends, {@code get} returns the last value of a key, as in grpc-java.
 * Keys are lower case.
 */
public final class Metadata {

    /** Fake of {@code io.grpc.Metadata.AsciiMarshaller}. */
    public interface AsciiMarshaller<T> {
        String toAsciiString(T value);

        T parseAsciiString(String serialized);
    }

    public static final AsciiMarshaller<String> ASCII_STRING_MARSHALLER = new AsciiMarshaller<String>() {
        @Override
        public String toAsciiString(String value) {
            return value;
        }

        @Override
        public String parseAsciiString(String serialized) {
            return serialized;
        }
    };

    /** Fake of {@code io.grpc.Metadata.Key}: equal by name. */
    public abstract static class Key<T> {

        private final String name;

        Key(String name) {
            this.name = name.toLowerCase(java.util.Locale.ROOT);
        }

        public static <T> Key<T> of(String name, AsciiMarshaller<T> marshaller) {
            return new AsciiKey<T>(name, marshaller);
        }

        public final String name() {
            return name;
        }

        abstract String toAscii(T value);

        abstract T fromAscii(String value);

        @Override
        public final boolean equals(Object o) {
            return o instanceof Key && ((Key<?>) o).name.equals(name);
        }

        @Override
        public final int hashCode() {
            return name.hashCode();
        }
    }

    private static final class AsciiKey<T> extends Key<T> {
        private final AsciiMarshaller<T> marshaller;

        AsciiKey(String name, AsciiMarshaller<T> marshaller) {
            super(name);
            this.marshaller = marshaller;
        }

        @Override
        String toAscii(T value) {
            return marshaller.toAsciiString(value);
        }

        @Override
        T fromAscii(String value) {
            return marshaller.parseAsciiString(value);
        }
    }

    private final List<String> names = new ArrayList<String>();
    private final List<String> values = new ArrayList<String>();
    private final boolean hostile;

    public Metadata() {
        this(false);
    }

    private Metadata(boolean hostile) {
        this.hostile = hostile;
    }

    /** Not in grpc-java: metadata whose {@code get} and {@code put} throw, for the fault tests. */
    public static Metadata hostile() {
        return new Metadata(true);
    }

    public <T> T get(Key<T> key) {
        if (hostile) {
            throw new UnsupportedOperationException("hostile metadata");
        }
        for (int i = names.size() - 1; i >= 0; i--) {
            if (names.get(i).equals(key.name())) {
                return key.fromAscii(values.get(i));
            }
        }
        return null;
    }

    public <T> void put(Key<T> key, T value) {
        if (hostile) {
            throw new UnsupportedOperationException("hostile metadata");
        }
        if (value == null) {
            throw new NullPointerException("value");
        }
        names.add(key.name());
        values.add(key.toAscii(value));
    }

    public Set<String> keys() {
        return new LinkedHashSet<String>(names);
    }

    /** Not in grpc-java: every value of a key, oldest first, for the tests. */
    public List<String> all(String name) {
        List<String> ret = new ArrayList<String>();
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equals(name)) {
                ret.add(values.get(i));
            }
        }
        return ret;
    }
}
