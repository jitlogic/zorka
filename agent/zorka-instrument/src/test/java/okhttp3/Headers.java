package okhttp3;

import java.util.ArrayList;
import java.util.List;

/** Test stand-in for OkHttp's {@code Headers}: name and value pairs, case-insensitive lookup. */
public final class Headers {
    final List<String> namesAndValues;

    Headers(List<String> namesAndValues) {
        this.namesAndValues = namesAndValues;
    }

    public String get(String name) {
        for (int i = namesAndValues.size() - 2; i >= 0; i -= 2) {
            if (namesAndValues.get(i).equalsIgnoreCase(name)) {
                return namesAndValues.get(i + 1);
            }
        }
        return null;
    }

    public int size() {
        return namesAndValues.size() / 2;
    }

    /** {@code Headers.Builder}. */
    public static final class Builder {
        final List<String> namesAndValues = new ArrayList<String>();

        public String get(String name) {
            return new Headers(namesAndValues).get(name);
        }

        public Builder set(String name, String value) {
            for (int i = 0; i < namesAndValues.size(); i += 2) {
                if (namesAndValues.get(i).equalsIgnoreCase(name)) {
                    namesAndValues.remove(i);
                    namesAndValues.remove(i);
                    i -= 2;
                }
            }
            namesAndValues.add(name);
            namesAndValues.add(value);
            return this;
        }

        public Headers build() {
            return new Headers(new ArrayList<String>(namesAndValues));
        }
    }
}
