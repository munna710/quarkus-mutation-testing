package io.quarkiverse.mutationtesting.test.devmode;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;

/**
 * Runs as a test of the application of {@code MutationRunFromDevUITest}, which is why its name does not
 * make it a test of this module.
 */
@QuarkusTest
public class GreetingET {

    @Test
    public void aBlankNameIsRejected() {
        RestAssured.given().queryParam("name", " ").get("/greeting").then().statusCode(400);
    }
}
