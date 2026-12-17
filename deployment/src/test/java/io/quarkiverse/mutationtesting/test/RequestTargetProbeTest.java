package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.dev.testing.TracingHandler;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class RequestTargetProbeTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(GuardedResource.class));

    @Test
    public void requestRejectedBeforeTheResourceMethodCountsAsUseOfTheResourceClass() {
        Set<String> touched = ConcurrentHashMap.newKeySet();
        TracingHandler.setTracingHandler(touched::add);
        try {
            RestAssured.get("/guarded").then().statusCode(403);
        } finally {
            TracingHandler.setTracingHandler(null);
        }

        assertThat(touched).contains(GuardedResource.class.getName());
    }

    @Path("/guarded")
    public static class GuardedResource {

        @GET
        @RolesAllowed("admin")
        public String admin() {
            return "admin";
        }
    }
}
