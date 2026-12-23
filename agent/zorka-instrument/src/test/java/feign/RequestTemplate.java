package feign;

/** Test stub named as OpenFeign's request template, with the members the agent reads through Dyn. */
public class RequestTemplate {

    private final MethodMetadata methodMetadata;
    private final Target<?> feignTarget;

    public RequestTemplate(MethodMetadata methodMetadata, Target<?> feignTarget) {
        this.methodMetadata = methodMetadata;
        this.feignTarget = feignTarget;
    }

    public MethodMetadata methodMetadata() {
        return methodMetadata;
    }

    public Target<?> feignTarget() {
        return feignTarget;
    }
}
