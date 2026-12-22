package org.springframework.web.servlet.mvc.method.annotation;

import org.springframework.core.MethodParameter;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;

/**
 * Fake of Spring MVC's return value processor base: {@code writeWithMessageConverters(T, MethodParameter,
 * ServletServerHttpRequest, ServletServerHttpResponse)} is the write call site, the converter work is {@link #write}.
 */
public abstract class AbstractMessageConverterMethodProcessor extends AbstractMessageConverterMethodArgumentResolver {

    protected <T> void writeWithMessageConverters(T value, MethodParameter returnType,
                                                  ServletServerHttpRequest inputMessage,
                                                  ServletServerHttpResponse outputMessage) throws Exception {
        write(value, outputMessage);
    }

    protected abstract void write(Object value, ServletServerHttpResponse outputMessage) throws Exception;
}
