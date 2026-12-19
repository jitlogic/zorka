package com.jitlogic.zorka.core.test.spy.support;

import com.jitlogic.zorka.api.CarrierAccess;

import java.util.Map;

/** Test carrier access over a {@code Map<String,String>} with lower-case names; may be made to throw. */
public class MapCarrierAccess implements CarrierAccess {

    private final boolean throwOnGet;
    private final boolean throwOnSet;

    public MapCarrierAccess() {
        this(false, false);
    }

    public MapCarrierAccess(boolean throwOnGet, boolean throwOnSet) {
        this.throwOnGet = throwOnGet;
        this.throwOnSet = throwOnSet;
    }

    @Override
    @SuppressWarnings("unchecked")
    public String get(Object carrier, String name) {
        if (throwOnGet) throw new IllegalStateException("get: carrier is not readable");
        return ((Map<String, String>) carrier).get(name);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void set(Object carrier, String name, String value) {
        if (throwOnSet) throw new UnsupportedOperationException("set: carrier is read-only");
        ((Map<String, String>) carrier).put(name, value);
    }
}
