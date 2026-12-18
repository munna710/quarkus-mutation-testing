package io.quarkiverse.mutationtesting.test;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.restassured.RestAssured;
import io.restassured.specification.RequestSpecification;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;

public class ClassLevelSecuritySwitchTest {

    private static final String ROLE_HEADER = "X-Role";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(UsersResource.class, MembersResource.class,
                    ConfiguredRoleResource.class, RoleHeaderAuthentication.class))
            .overrideConfigKey("app.role", "user");

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void theRolesOfTheClassApplyWhileTheMutantRemovesTheRolesOfTheMethod() {
        as("user").get("/users/admin").then().statusCode(403);

        System.setProperty(ActiveMutant.PROPERTY, UsersResource.class.getName() + "#admin:" + RolesAllowed.class.getName());

        as("user").get("/users/admin").then().statusCode(200);
        as("guest").get("/users/admin").then().statusCode(403);
        RestAssured.get("/users/admin").then().statusCode(401);
    }

    @Test
    public void authenticatedOfTheClassAppliesWhileTheMutantRemovesDenyAllOfTheMethod() {
        as("guest").get("/members/denied").then().statusCode(403);

        System.setProperty(ActiveMutant.PROPERTY, MembersResource.class.getName() + "#denied:" + DenyAll.class.getName());

        as("guest").get("/members/denied").then().statusCode(200);
        RestAssured.get("/members/denied").then().statusCode(401);
    }

    @Test
    public void theRolesOfTheClassThatComeFromTheConfigurationApplyWhileTheMutantIsActive() {
        as("user").get("/configured/denied").then().statusCode(403);

        System.setProperty(ActiveMutant.PROPERTY,
                ConfiguredRoleResource.class.getName() + "#denied:" + DenyAll.class.getName());

        as("user").get("/configured/denied").then().statusCode(200);
        as("guest").get("/configured/denied").then().statusCode(403);
    }

    private static RequestSpecification as(String role) {
        return RestAssured.given().header(ROLE_HEADER, role);
    }

    @Path("/users")
    @RolesAllowed("user")
    public static class UsersResource {

        @GET
        @Path("/admin")
        @RolesAllowed("admin")
        public String admin() {
            return "admin";
        }
    }

    @Path("/members")
    @Authenticated
    public static class MembersResource {

        @GET
        @Path("/denied")
        @DenyAll
        public String denied() {
            return "denied";
        }
    }

    @Path("/configured")
    @RolesAllowed("${app.role}")
    public static class ConfiguredRoleResource {

        @GET
        @Path("/denied")
        @DenyAll
        public String denied() {
            return "denied";
        }
    }

    /**
     * Signs in whoever sends a role in a header, so that a test can tell a request without an identity from one
     * with the wrong role.
     */
    @ApplicationScoped
    public static class RoleHeaderAuthentication implements HttpAuthenticationMechanism {

        @Override
        public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviderManager) {
            String role = context.request().getHeader(ROLE_HEADER);
            if (role == null) {
                return Uni.createFrom().nullItem();
            }
            return Uni.createFrom().item(QuarkusSecurityIdentity.builder().setPrincipal(() -> role).addRole(role).build());
        }

        @Override
        public Uni<ChallengeData> getChallenge(RoutingContext context) {
            return Uni.createFrom().item(new ChallengeData(401, "WWW-Authenticate", "Role"));
        }
    }
}
