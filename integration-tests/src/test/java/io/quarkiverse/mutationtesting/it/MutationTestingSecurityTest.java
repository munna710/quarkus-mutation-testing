package io.quarkiverse.mutationtesting.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

@QuarkusTest
public class MutationTestingSecurityTest {

    @Test
    @TestSecurity(user = "alice", roles = "admin")
    public void testAdminAllowedForAdminRole() {
        given()
                .when().get("/mutation-testing/admin")
                .then()
                .statusCode(200)
                .body(is("secret"));
    }

    @Test
    @TestSecurity(user = "bob", roles = "user")
    public void testAdminForbiddenForOtherRole() {
        given()
                .when().get("/mutation-testing/admin")
                .then()
                .statusCode(403);
    }
}
