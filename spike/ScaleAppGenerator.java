import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Generates a Quarkus application of a chosen size, to measure how the mutation runner scales.
 * Every domain adds one resource with five annotation targets, one service and one test class with
 * nine tests. The tests are written so that three of the five mutants are killed and two survive
 * ({@code @RolesAllowed} on {@code audit} and {@code @NotBlank} on {@code echo} are only tested on
 * the happy path), which gives a known answer to compare the runner against.
 * <p>
 * {@code --with-extension} adds the mutation testing extension of this repository as a dependency, which
 * the runner needs to switch mutants at run time. The extension must be installed first.
 * <p>
 * Usage: java ScaleAppGenerator.java OUTPUT_DIR DOMAINS [--with-extension]
 */
public class ScaleAppGenerator {

    private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <groupId>org.acme</groupId>
                <artifactId>scale-app</artifactId>
                <version>1.0.0-SNAPSHOT</version>

                <properties>
                    <maven.compiler.release>25</maven.compiler.release>
                    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                    <quarkus.version>4.0.2</quarkus.version>
                    <compiler-plugin.version>3.14.1</compiler-plugin.version>
                    <surefire-plugin.version>3.5.6</surefire-plugin.version>
                </properties>

                <dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>io.quarkus</groupId>
                            <artifactId>quarkus-bom</artifactId>
                            <version>${quarkus.version}</version>
                            <type>pom</type>
                            <scope>import</scope>
                        </dependency>
                    </dependencies>
                </dependencyManagement>

                <dependencies>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-rest</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-security</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-narayana-jta</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-hibernate-validator</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-junit</artifactId>
                        <scope>test</scope>
                    </dependency>
                    <dependency>
                        <groupId>io.quarkus</groupId>
                        <artifactId>quarkus-test-security</artifactId>
                        <scope>test</scope>
                    </dependency>
                    <dependency>
                        <groupId>io.rest-assured</groupId>
                        <artifactId>rest-assured</artifactId>
                        <scope>test</scope>
                    </dependency>
                </dependencies>

                <build>
                    <plugins>
                        <plugin>
                            <groupId>io.quarkus</groupId>
                            <artifactId>quarkus-maven-plugin</artifactId>
                            <version>${quarkus.version}</version>
                            <extensions>true</extensions>
                            <executions>
                                <execution>
                                    <goals>
                                        <goal>build</goal>
                                    </goals>
                                </execution>
                            </executions>
                        </plugin>
                        <plugin>
                            <artifactId>maven-compiler-plugin</artifactId>
                            <version>${compiler-plugin.version}</version>
                            <configuration>
                                <parameters>true</parameters>
                            </configuration>
                        </plugin>
                        <plugin>
                            <artifactId>maven-surefire-plugin</artifactId>
                            <version>${surefire-plugin.version}</version>
                            <configuration>
                                <systemPropertyVariables>
                                    <java.util.logging.manager>org.jboss.logmanager.LogManager</java.util.logging.manager>
                                </systemPropertyVariables>
                            </configuration>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

    private static final String SERVICE = """
            package org.acme.scale;

            import jakarta.enterprise.context.ApplicationScoped;

            @ApplicationScoped
            public class DomainNNNService {

                public int discountPercent(int quantity) {
                    if (quantity >= 100) {
                        return 20;
                    }
                    if (quantity >= 10) {
                        return 10;
                    }
                    return 0;
                }

                public long priceInCents(long unitPriceInCents, int quantity) {
                    long gross = unitPriceInCents * quantity;
                    return gross - gross * discountPercent(quantity) / 100;
                }
            }
            """;

    private static final String RESOURCE = """
            package org.acme.scale;

            import jakarta.annotation.security.RolesAllowed;
            import jakarta.enterprise.context.ApplicationScoped;
            import jakarta.inject.Inject;
            import jakarta.transaction.Status;
            import jakarta.transaction.TransactionSynchronizationRegistry;
            import jakarta.transaction.Transactional;
            import jakarta.validation.constraints.NotBlank;
            import jakarta.ws.rs.GET;
            import jakarta.ws.rs.Path;
            import jakarta.ws.rs.QueryParam;

            @Path("/dNNN")
            @ApplicationScoped
            public class DomainNNNResource {

                @Inject
                DomainNNNService service;

                @Inject
                TransactionSynchronizationRegistry transactionRegistry;

                @GET
                @Path("/price")
                public long price(@QueryParam("unit") long unitPriceInCents, @QueryParam("quantity") int quantity) {
                    return service.priceInCents(unitPriceInCents, quantity);
                }

                @GET
                @Path("/admin")
                @RolesAllowed("admin")
                public String admin() {
                    return "secret";
                }

                @GET
                @Path("/audit")
                @RolesAllowed("auditor")
                public String audit() {
                    return "audit";
                }

                @GET
                @Path("/transaction")
                @Transactional
                public boolean insideTransaction() {
                    return transactionRegistry.getTransactionStatus() == Status.STATUS_ACTIVE;
                }

                @GET
                @Path("/greet")
                public String greet(@NotBlank @QueryParam("name") String name) {
                    return "Hello " + name;
                }

                @GET
                @Path("/echo")
                public String echo(@NotBlank @QueryParam("text") String text) {
                    return text;
                }
            }
            """;

    private static final String TEST = """
            package org.acme.scale;

            import static io.restassured.RestAssured.given;
            import static org.hamcrest.Matchers.is;

            import org.junit.jupiter.api.Test;

            import io.quarkus.test.junit.QuarkusTest;
            import io.quarkus.test.security.TestSecurity;

            @QuarkusTest
            public class DomainNNNTest {

                @Test
                public void priceWithBulkDiscount() {
                    given().queryParam("unit", 1000).queryParam("quantity", 10)
                            .when().get("/dNNN/price")
                            .then().statusCode(200).body(is("9000"));
                }

                @Test
                public void priceWithoutDiscount() {
                    given().queryParam("unit", 1000).queryParam("quantity", 3)
                            .when().get("/dNNN/price")
                            .then().statusCode(200).body(is("3000"));
                }

                @Test
                @TestSecurity(user = "alice", roles = "admin")
                public void adminAllowedForAdminRole() {
                    given().when().get("/dNNN/admin").then().statusCode(200).body(is("secret"));
                }

                @Test
                @TestSecurity(user = "bob", roles = "user")
                public void adminForbiddenForOtherRole() {
                    given().when().get("/dNNN/admin").then().statusCode(403);
                }

                @Test
                @TestSecurity(user = "carol", roles = "auditor")
                public void auditAllowedForAuditorRole() {
                    given().when().get("/dNNN/audit").then().statusCode(200).body(is("audit"));
                }

                @Test
                public void methodRunsInsideTransaction() {
                    given().when().get("/dNNN/transaction").then().statusCode(200).body(is("true"));
                }

                @Test
                public void greetRejectsBlankName() {
                    given().queryParam("name", " ").when().get("/dNNN/greet").then().statusCode(400);
                }

                @Test
                public void greetAcceptsName() {
                    given().queryParam("name", "Quarkus")
                            .when().get("/dNNN/greet")
                            .then().statusCode(200).body(is("Hello Quarkus"));
                }

                @Test
                public void echoReturnsText() {
                    given().queryParam("text", "ping")
                            .when().get("/dNNN/echo")
                            .then().statusCode(200).body(is("ping"));
                }
            }
            """;

    private static final String DEPENDENCIES = "<dependencies>\n";

    private static final String EXTENSION = """
                    <dependency>
                        <groupId>io.quarkiverse.mutationtesting</groupId>
                        <artifactId>quarkus-mutation-testing</artifactId>
                        <version>999-SNAPSHOT</version>
                    </dependency>
            """;

    public static void main(String[] args) throws IOException {
        Path output = Path.of(args[0]).toAbsolutePath();
        int domains = Integer.parseInt(args[1]);
        Path main = output.resolve("src/main/java/org/acme/scale");
        Path test = output.resolve("src/test/java/org/acme/scale");
        Files.createDirectories(main);
        Files.createDirectories(test);
        String pom = POM;
        if (args.length > 2 && args[2].equals("--with-extension")) {
            int dependencies = pom.lastIndexOf(DEPENDENCIES) + DEPENDENCIES.length();
            pom = pom.substring(0, dependencies) + EXTENSION + pom.substring(dependencies);
        }
        Files.writeString(output.resolve("pom.xml"), pom);
        for (int i = 0; i < domains; i++) {
            String id = String.format("%03d", i);
            Files.writeString(main.resolve("Domain" + id + "Service.java"), SERVICE.replace("NNN", id));
            Files.writeString(main.resolve("Domain" + id + "Resource.java"), RESOURCE.replace("NNN", id));
            Files.writeString(test.resolve("Domain" + id + "Test.java"), TEST.replace("NNN", id));
        }
        System.out.println("Generated " + domains + " domains in " + output + ": " + (domains * 5) + " annotation targets, "
                + (domains * 9) + " tests");
    }
}
