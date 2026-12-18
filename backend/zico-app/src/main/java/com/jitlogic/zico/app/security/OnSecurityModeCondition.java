package com.jitlogic.zico.app.security;

import java.util.Arrays;
import java.util.Map;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Backs {@link ConditionalOnSecurityMode}. */
class OnSecurityModeCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Map<String, Object> attributes = metadata.getAnnotationAttributes(ConditionalOnSecurityMode.class.getName());
        if (attributes == null) {
            return false;
        }
        SecurityMode[] modes = (SecurityMode[]) attributes.get("value");
        return Arrays.asList(modes).contains(SecurityMode.of(context.getEnvironment()));
    }
}
