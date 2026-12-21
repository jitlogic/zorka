package com.rabbitmq.stream;

import java.util.Map;

/** A stream message: only the members the Module reads. */
public interface Message {

    Properties getProperties();

    /** The application properties; null when the message was built without any (every codec). */
    Map<String, Object> getApplicationProperties();

    byte[] getBodyAsBinary();
}
