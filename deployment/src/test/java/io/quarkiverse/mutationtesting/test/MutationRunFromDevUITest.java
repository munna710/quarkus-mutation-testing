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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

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

    @Test
    public void theTestsRunWithTheMutantsAlthoughThePropertyIsNotSet() throws Exception {
        assertThat(mutants()).singleElement().satisfies(mutant -> assertThat(mutant.get("result")).isNull());

        startTheRun();

        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> assertThat(mutants()).singleElement().satisfies(mutant -> {
            assertThat(mutant.get("methodName")).isEqualTo("greet");
            assertThat(mutant.get("result")).isEqualTo("KILLED");
            assertThat((String) mutant.get("detail")).endsWith("GreetingET#aBlankNameIsRejected()");
        }));
        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> assertThat(System.getProperty(ENABLED)).isNull());
    }

    /**
     * The answer comes when the run is over, which can be after this class stops waiting for it. What the
     * run did is seen in the report.
     */
    private void startTheRun() throws Exception {
        try {
            executeJsonRPCMethod(Map.class, "runMutants");
        } catch (RuntimeException stillRunning) {
            assertThat(stillRunning).hasMessageContaining("message not returned");
        }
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
