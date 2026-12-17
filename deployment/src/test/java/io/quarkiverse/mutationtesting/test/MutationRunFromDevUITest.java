package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.test.devmode.GreetingET;
import io.quarkiverse.mutationtesting.test.devmode.GreetingResource;
import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;

public class MutationRunFromDevUITest extends DevUIJsonRPCTest {

    private static final String ENABLED = "quarkus.mutation-testing.enabled";

    private static final Duration LONGER_THAN_THE_RUN = Duration.ofMinutes(3);

    private static final Path REPORTS = reports();

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addClass(GreetingResource.class).addAsResource(
                    new StringAsset("quarkus.mutation-testing.report.directory=" + REPORTS + "\n"
                            + "quarkus.http.test-port=0\n"),
                    "application.properties"))
            .setTestArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClass(GreetingET.class));

    public MutationRunFromDevUITest() {
        super("quarkus-mutation-testing");
    }

    @BeforeEach
    void clearPreviousReport() throws IOException {
        try (Stream<Path> files = Files.walk(REPORTS)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                if (!file.equals(REPORTS)) {
                    Files.delete(file);
                }
            }
        }
    }

    @Test
    public void theTestsRunWithTheMutantsAlthoughThePropertyIsNotSet() throws Exception {
        assertThat(mutants()).hasSize(2).allSatisfy(mutant -> assertThat(mutant.get("result")).isNull());

        startTheRun("runMutants", Map.of());

        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> {
            List<Map<String, Object>> current = mutants();
            assertThat(mutant(current, "greet")).satisfies(mutant -> {
                assertThat(mutant.get("result")).isEqualTo("KILLED");
                assertThat((String) mutant.get("detail")).endsWith("GreetingET#aBlankNameIsRejected()");
            });
            assertThat(mutant(current, "farewell"))
                    .satisfies(mutant -> assertThat(mutant.get("result")).isEqualTo("NO_COVERAGE"));
        });
        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> assertThat(System.getProperty(ENABLED)).isNull());
    }

    @Test
    public void oneMutantCanBeRunOnItsOwn() throws Exception {
        List<Map<String, Object>> before = mutants();
        assertThat(before).hasSize(2).allSatisfy(mutant -> assertThat(mutant.get("result")).isNull());
        String greet = (String) mutant(before, "greet").get("name");

        startTheRun("runMutant", Map.of("mutant", greet));

        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> {
            List<Map<String, Object>> current = mutants();
            assertThat(mutant(current, "greet")).satisfies(mutant -> {
                assertThat(mutant.get("result")).isEqualTo("KILLED");
                assertThat((String) mutant.get("detail")).endsWith("GreetingET#aBlankNameIsRejected()");
            });
            assertThat(mutant(current, "farewell")).satisfies(mutant -> assertThat(mutant.get("result")).isNull());
        });
        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> {
            assertThat(System.getProperty(ENABLED)).isNull();
            assertThat(System.getProperty(MutantInvocations.ONLY_MUTANT_PROPERTY)).isNull();
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    public void detailsOfAMutantIncludeSourceLocationAndReachingTests() throws Exception {
        String greet = (String) mutant(mutants(), "greet").get("name");
        startTheRun("runMutant", Map.of("mutant", greet));
        await().atMost(LONGER_THAN_THE_RUN)
                .untilAsserted(() -> assertThat(mutant(mutants(), "greet").get("result")).isEqualTo("KILLED"));

        Map<String, Object> details = executeJsonRPCMethod(Map.class, "getMutantDetails", Map.of("mutant", greet));

        assertThat(details.get("name")).isEqualTo(greet);
        assertThat(details.get("annotation")).isEqualTo("jakarta.validation.constraints.NotBlank");
        assertThat(details.get("result")).isEqualTo("KILLED");
        Map<String, Object> sourceLocation = (Map<String, Object>) details.get("sourceLocation");
        assertThat((String) sourceLocation.get("file")).endsWith("GreetingResource.java");
        assertThat(((Number) sourceLocation.get("line")).intValue()).isGreaterThan(1);
        List<Map<String, Object>> reachingTests = (List<Map<String, Object>>) details.get("reachingTests");
        assertThat(reachingTests).singleElement().satisfies(test -> {
            assertThat(test.get("className")).isEqualTo(GreetingET.class.getName());
            assertThat((String) test.get("sourceFile")).endsWith("GreetingET.java");
        });
    }

    /**
     * The answer comes when the run is over, which can be after this class stops waiting for it. What the
     * run did is seen in the report.
     */
    private void startTheRun(String method, Map<String, Object> params) throws Exception {
        try {
            if (params.isEmpty()) {
                executeJsonRPCMethod(Map.class, method);
            } else {
                executeJsonRPCMethod(Map.class, method, params);
            }
        } catch (RuntimeException stillRunning) {
            assertThat(stillRunning).hasMessageContaining("message not returned");
        }
    }

    private static Map<String, Object> mutant(List<Map<String, Object>> mutants, String methodName) {
        return mutants.stream()
                .filter(m -> methodName.equals(m.get("methodName")))
                .findFirst()
                .orElseThrow();
    }

    @AfterAll
    static void deleteTheReports() throws IOException {
        try (Stream<Path> files = Files.walk(REPORTS)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> mutants() throws Exception {
        Map<String, Object> lastRun = executeJsonRPCMethod(Map.class, "getMutants");
        return (List<Map<String, Object>>) lastRun.get("mutants");
    }

    private static Path reports() {
        try {
            return Files.createTempDirectory("mutation-testing-dev-ui-run");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
