package io.quarkiverse.mutationtesting.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

@QuarkusTest
public class MutationTestingResourceTest {

    @Test
    public void testHelloEndpoint() {
        given()
                .when().get("/mutation-testing")
                .then()
                .statusCode(200)
                .body(is("Hello mutation-testing"));
    }

    @Test
    public void testPriceWithBulkDiscount() {
        given()
                .queryParam("unit", 1000)
                .queryParam("quantity", 10)
                .when().get("/mutation-testing/price")
                .then()
                .statusCode(200)
                .body(is("9000"));
    }

    @Test
    public void testPriceWithoutDiscount() {
        given()
                .queryParam("unit", 1000)
                .queryParam("quantity", 3)
                .when().get("/mutation-testing/price")
                .then()
                .statusCode(200)
                .body(is("3000"));
    }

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

    @Test
    public void testMethodRunsInsideTransaction() {
        given()
                .when().get("/mutation-testing/transaction")
                .then()
                .statusCode(200)
                .body(is("true"));
    }

    @Test
    public void testGreetRejectsBlankName() {
        given()
                .queryParam("name", " ")
                .when().get("/mutation-testing/greet")
                .then()
                .statusCode(400);
    }

    @Test
    public void testGreetAcceptsName() {
        given()
                .queryParam("name", "Quarkus")
                .when().get("/mutation-testing/greet")
                .then()
                .statusCode(200)
                .body(is("Hello Quarkus"));
    }
}
