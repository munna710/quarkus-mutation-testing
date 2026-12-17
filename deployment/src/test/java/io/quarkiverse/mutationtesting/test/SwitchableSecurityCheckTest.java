package io.quarkiverse.mutationtesting.test;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class SwitchableSecurityCheckTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(GuardedResource.class));

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void activeMutantRemovesTheRolesCheckOfItsMethodOnlyWhileItIsActive() {
        RestAssured.get("/guarded/admin").then().statusCode(403);

        System.setProperty(ActiveMutant.PROPERTY,
                GuardedResource.class.getName() + "#admin:" + RolesAllowed.class.getName());
        RestAssured.get("/guarded/admin").then().statusCode(200);
        RestAssured.get("/guarded/audit").then().statusCode(403);

        System.clearProperty(ActiveMutant.PROPERTY);
        RestAssured.get("/guarded/admin").then().statusCode(403);
    }

    @Path("/guarded")
    public static class GuardedResource {

        @GET
        @Path("/admin")
        @RolesAllowed("admin")
        public String admin() {
            return "admin";
        }

        @GET
        @Path("/audit")
        @RolesAllowed("auditor")
        public String audit() {
            return "audit";
        }
    }
}
