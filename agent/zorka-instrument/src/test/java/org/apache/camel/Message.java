package org.apache.camel;

public interface Message {
    Object getHeader(String name);

    Object getHeader(String name, Object defaultValue);

    <T> T getHeader(String name, Class<T> type);

    void setHeader(String name, Object value);
}
