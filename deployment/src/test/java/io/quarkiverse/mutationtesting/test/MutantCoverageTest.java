package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.QueryParam;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class MutantCoverageTest {

    private static final String RESOURCE = CoveredResource.class.getName();

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(CoveredResource.class));

    Path coverage;

    @BeforeEach
    public void recordCoverage() throws IOException {
        coverage = Files.createTempDirectory("mutant-coverage").resolve("coverage.txt");
        System.setProperty(MutantCoverage.FILE_PROPERTY, coverage.toString());
    }

    @AfterEach
    public void stopRecording() throws IOException {
        System.clearProperty(MutantCoverage.FILE_PROPERTY);
        System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        System.clearProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY);
        Files.deleteIfExists(coverage);
        Files.deleteIfExists(coverage.getParent());
    }

    @Test
    public void methodsWhoseAnnotationsTookPartInTheCallAreRecordedForTheRunningTest() throws IOException {
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, "org.acme.FirstTest");
        RestAssured.get("/covered/admin").then().statusCode(403);
        RestAssured.get("/covered/greet?name=a").then().statusCode(200);

        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, "org.acme.SecondTest");
        RestAssured.get("/covered/greet").then().statusCode(400);
        RestAssured.get("/covered/save").then().statusCode(200);
        RestAssured.get("/covered/save").then().statusCode(200);

        assertThat(Files.readAllLines(coverage)).containsExactlyInAnyOrder(
                "org.acme.FirstTest\t" + RESOURCE + "#admin",
                "org.acme.FirstTest\t" + RESOURCE + "#admin()",
                "org.acme.FirstTest\t" + RESOURCE + "#greet",
                "org.acme.FirstTest\t" + RESOURCE + "#greet(java.lang.String)",
                "org.acme.SecondTest\t" + RESOURCE + "#greet",
                "org.acme.SecondTest\t" + RESOURCE + "#greet(java.lang.String)",
                "org.acme.SecondTest\t" + RESOURCE + "#save",
                "org.acme.SecondTest\t" + RESOURCE + "#save()");
    }

    @Test
    public void aFileThatWasStartedAgainGetsWhatTheSameApplicationRecordedBefore() throws IOException {
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, "org.acme.FirstTest");
        RestAssured.get("/covered/admin").then().statusCode(403);
        RestAssured.get("/covered/save").then().statusCode(200);
        Files.delete(coverage);

        RestAssured.get("/covered/admin").then().statusCode(403);
        RestAssured.get("/covered/save").then().statusCode(200);

        assertThat(Files.readAllLines(coverage)).containsExactlyInAnyOrder(
                "org.acme.FirstTest\t" + RESOURCE + "#admin",
                "org.acme.FirstTest\t" + RESOURCE + "#admin()",
                "org.acme.FirstTest\t" + RESOURCE + "#save",
                "org.acme.FirstTest\t" + RESOURCE + "#save()");
    }

    @Test
    public void theTestIsRecordedNextToItsClassWhenItsNameIsKnown() throws IOException {
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, "org.acme.FirstTest");
        System.setProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY, "org.acme.FirstTest#forbidden()");
        RestAssured.get("/covered/admin").then().statusCode(403);
        System.setProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY, "org.acme.FirstTest#allowed()");
        RestAssured.get("/covered/admin").then().statusCode(403);

        assertThat(Files.readAllLines(coverage)).containsExactly(
                "org.acme.FirstTest\t" + RESOURCE + "#admin\torg.acme.FirstTest#forbidden()",
                "org.acme.FirstTest\t" + RESOURCE + "#admin()\torg.acme.FirstTest#forbidden()",
                "org.acme.FirstTest\t" + RESOURCE + "#admin\torg.acme.FirstTest#allowed()",
                "org.acme.FirstTest\t" + RESOURCE + "#admin()\torg.acme.FirstTest#allowed()");
    }

    @Test
    public void nothingIsRecordedOutsideATest() {
        System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);

        RestAssured.get("/covered/admin").then().statusCode(403);

        assertThat(coverage).doesNotExist();
    }

    @jakarta.ws.rs.Path("/covered")
    public static class CoveredResource {

        @GET
        @jakarta.ws.rs.Path("/admin")
        @RolesAllowed("admin")
        public String admin() {
            return "admin";
        }

        @GET
        @jakarta.ws.rs.Path("/greet")
        public String greet(@NotBlank @QueryParam("name") String name) {
            return "Hello " + name;
        }

        @GET
        @jakarta.ws.rs.Path("/save")
        @Transactional
        public String save() {
            return "saved";
        }

        @GET
        @jakarta.ws.rs.Path("/plain")
        public String plain() {
            return "plain";
        }
    }
}