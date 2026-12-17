package io.quarkiverse.mutationtesting.test;

import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.security.Authenticated;
import io.quarkus.security.PermissionsAllowed;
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

    @Test
    public void activeMutantRemovesTheCheckOfAuthenticated() {
        assertMutantOpensOnlyItsMethod("authenticated", Authenticated.class);
    }

    @Test
    public void activeMutantRemovesTheCheckOfDenyAll() {
        assertMutantOpensOnlyItsMethod("denied", DenyAll.class);
    }

    @Test
    public void activeMutantRemovesTheCheckOfPermissionsAllowed() {
        assertMutantOpensOnlyItsMethod("permitted", PermissionsAllowed.class);
    }

    @Test
    public void mutantOfAnAnnotationThatIsNotASecurityAnnotationLeavesTheCheckInPlace() {
        System.setProperty(ActiveMutant.PROPERTY, GuardedResource.class.getName() + "#admin:" + GET.class.getName());

        assertRejected("admin");
    }

    private static void assertMutantOpensOnlyItsMethod(String method, Class<?> annotation) {
        assertRejected(method);

        System.setProperty(ActiveMutant.PROPERTY,
                GuardedResource.class.getName() + "#" + method + ":" + annotation.getName());
        RestAssured.get("/guarded/" + method).then().statusCode(200);
        assertRejected("admin");

        System.clearProperty(ActiveMutant.PROPERTY);
        assertRejected(method);
    }

    private static void assertRejected(String method) {
        RestAssured.get("/guarded/" + method).then().statusCode(anyOf(is(401), is(403)));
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

        @GET
        @Path("/authenticated")
        @Authenticated
        public String authenticated() {
            return "authenticated";
        }

        @GET
        @Path("/denied")
        @DenyAll
        public String denied() {
            return "denied";
        }

        @GET
        @Path("/permitted")
        @PermissionsAllowed("read")
        public String permitted() {
            return "permitted";
        }
    }
}
