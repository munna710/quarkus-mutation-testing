package io.quarkiverse.mutationtesting.runtime;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.ResourceInfo;

import io.quarkus.dev.testing.TracingHandler;

/**
 * Reports the resource class a request was routed to as a class used by the running test.
 * <p>
 * Dev mode records the classes a test uses when one of their methods is entered. A request that
 * security or validation rejects never enters the resource method, so the test that checks the
 * rejection is not counted as a user of the resource class and is left out when the tests affected
 * by a change to that class are selected. Those are the tests that kill an annotation mutant.
 */
@Singleton
public class RequestTargetProbe implements ContainerResponseFilter {

    private final ResourceInfo resourceInfo;

    @Inject
    public RequestTargetProbe(ResourceInfo resourceInfo) {
        this.resourceInfo = resourceInfo;
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        Class<?> resourceClass = resourceInfo.getResourceClass();
        if (resourceClass != null) {
            TracingHandler.trace(resourceClass.getName());
        }
    }
}
