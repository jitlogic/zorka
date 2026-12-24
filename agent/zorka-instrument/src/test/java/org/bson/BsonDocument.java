package org.bson;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/** Test stub named as the bson document; notes every key whose value is asked for. */
public class BsonDocument extends AbstractMap<String, BsonValue> {

    private final Map<String, BsonValue> values = new LinkedHashMap<String, BsonValue>();
    private final List<String> asked = new ArrayList<String>();

    public BsonDocument append(String key, BsonValue value) {
        values.put(key, value);
        return this;
    }

    public BsonDocument append(String key, String value) {
        return append(key, new BsonString(value));
    }

    public String getFirstKey() {
        if (values.isEmpty()) {
            throw new NoSuchElementException();
        }
        return values.keySet().iterator().next();
    }

    @Override
    public BsonValue get(Object key) {
        asked.add(String.valueOf(key));
        return values.get(key);
    }

    @Override
    public Set<Map.Entry<String, BsonValue>> entrySet() {
        asked.add("*");
        return values.entrySet();
    }

    /** The keys asked for so far; {@code *} for a walk over all. */
    public List<String> asked() {
        return asked;
    }
}
