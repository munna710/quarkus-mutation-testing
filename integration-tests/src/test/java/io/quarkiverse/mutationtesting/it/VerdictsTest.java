package io.quarkiverse.mutationtesting.it;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

@QuarkusTest
public class VerdictsTest {

    private static final AtomicInteger RUNS = new AtomicInteger();

    /**
     * Only asks as an administrator, so it passes whether the role is required or not.
     */
    @Test
    @TestSecurity(user = "alice", roles = "admin")
    public void testAdministratorReadsUnchecked() {
        given()
                .when().get("/verdicts/unchecked")
                .then()
                .statusCode(200)
                .body(is("unchecked"));
    }

    /**
     * Fails whenever it runs again in the same JVM, so its failure with a mutant shows nothing.
     */
    @Test
    public void testBlankNameIsRejectedOnce() {
        given()
                .queryParam("name", " ")
                .when().get("/verdicts/once")
                .then()
                .statusCode(400);
        assertThat(RUNS.incrementAndGet()).isEqualTo(1);
    }
}
