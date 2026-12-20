package org.glassfish.jersey.server.model;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.glassfish.jersey.process.Inflector;
import org.glassfish.jersey.server.ContainerResponse;
import org.glassfish.jersey.server.internal.process.RequestProcessingContext;

/**
 * Test stub under Jersey's name ({@code JERSEY_RESOURCE} hooks {@code apply(RequestProcessingContext)}). The
 * {@code Inflector} gives it the synthetic bridge {@code apply(Object)} of the real class; the getters count
 * their calls, so a Probe that ran twice per request shows.
 */
public class ResourceMethodInvoker implements Inflector<RequestProcessingContext, ContainerResponse> {

    private int classReads;

    private final Object resourceClass;
    private final Object resourceMethod;
    private final ContainerResponse response;
    private final RuntimeException failure;
    private final boolean failGetters;

    /**
     * @param resourceClass  the {@code getResourceClass()} result: a {@code Class}, or a hostile value
     * @param resourceMethod the {@code getResourceMethod()} result: a {@code Method}, or a hostile value
     * @param response       what {@code apply} returns, unless {@code failure}
     * @param failure        what {@code apply} throws, when not null
     */
    public ResourceMethodInvoker(Object resourceClass, Object resourceMethod, ContainerResponse response,
                                 RuntimeException failure, boolean failGetters) {
        this.resourceClass = resourceClass;
        this.resourceMethod = resourceMethod;
        this.response = response;
        this.failure = failure;
        this.failGetters = failGetters;
    }

    public Object getResourceClass() {
        classReads++;
        if (failGetters) {
            throw new InjectedFault("ResourceMethodInvoker.getResourceClass");
        }
        return resourceClass;
    }

    public Object getResourceMethod() {
        if (failGetters) {
            throw new InjectedFault("ResourceMethodInvoker.getResourceMethod");
        }
        return resourceMethod;
    }

    @Override
    public ContainerResponse apply(RequestProcessingContext ctx) {
        if (failure != null) {
            throw failure;
        }
        return response;
    }

    /** @return how many times {@code getResourceClass()} was called (read by reflection: own class loader) */
    public int classReads() {
        return classReads;
    }
}
