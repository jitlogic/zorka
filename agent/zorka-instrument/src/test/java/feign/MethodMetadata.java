package feign;

import java.lang.reflect.Method;

/** Test stub named as OpenFeign's metadata of an interface method. */
public class MethodMetadata {

    private final Method method;

    public MethodMetadata(Method method) {
        this.method = method;
    }

    public Method method() {
        return method;
    }
}
