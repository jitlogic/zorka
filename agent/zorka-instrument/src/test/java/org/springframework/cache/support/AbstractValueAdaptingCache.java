package org.springframework.cache.support;

import org.springframework.cache.Cache;

/** Fake of Spring's base class: the gets go through {@code lookup}; a stored null is a marker. */
public abstract class AbstractValueAdaptingCache implements Cache {

    private static final Object NULL = new Object();

    @Override
    public ValueWrapper get(Object key) {
        return toValueWrapper(lookup(key));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(Object key, Class<T> type) {
        Object value = fromStoreValue(lookup(key));
        if (value != null && type != null && !type.isInstance(value)) {
            throw new IllegalStateException("Cached value is not of required type " + type.getName());
        }
        return (T) value;
    }

    protected abstract Object lookup(Object key);

    protected Object toStoreValue(Object userValue) {
        return userValue == null ? NULL : userValue;
    }

    protected Object fromStoreValue(Object storeValue) {
        return storeValue == NULL ? null : storeValue;
    }

    protected ValueWrapper toValueWrapper(Object storeValue) {
        if (storeValue == null) {
            return null;
        }
        Object value = fromStoreValue(storeValue);
        return () -> value;
    }
}
