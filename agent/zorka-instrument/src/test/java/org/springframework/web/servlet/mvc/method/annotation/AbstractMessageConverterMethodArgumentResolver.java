package org.springframework.web.servlet.mvc.method.annotation;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;

import java.lang.reflect.Type;

/**
 * Fake of Spring MVC's argument resolver base: {@code readWithMessageConverters(HttpInputMessage, MethodParameter,
 * Type)} is the read call site, the converter work is {@link #convert} (a subclass's).
 */
public abstract class AbstractMessageConverterMethodArgumentResolver {

    protected Object readWithMessageConverters(HttpInputMessage inputMessage, MethodParameter parameter, Type type)
        throws Exception {
        return convert(inputMessage);
    }

    protected abstract Object convert(HttpInputMessage inputMessage) throws Exception;
}
