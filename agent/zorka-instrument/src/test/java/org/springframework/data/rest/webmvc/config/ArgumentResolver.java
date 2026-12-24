package org.springframework.data.rest.webmvc.config;

/** Stands for Spring MVC's {@code HandlerMethodArgumentResolver}, whose method returns {@code Object}. */
public interface ArgumentResolver {

    Object resolveArgument(Object parameter, Object mavContainer, Object webRequest, Object binderFactory)
        throws Exception;
}
