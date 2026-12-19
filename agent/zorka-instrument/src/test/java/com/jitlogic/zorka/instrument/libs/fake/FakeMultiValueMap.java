package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for Spring's {@code MultiValueMap<K, V>}: generic, so an implementation gets a bridge {@code add}. */
public interface FakeMultiValueMap<K, V> {

    void add(K key, V value);
}
