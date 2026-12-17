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
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.test.devmode.GreetingET;
import io.quarkiverse.mutationtesting.test.devmode.GreetingResource;
import io.quarkus.test.ContinuousTestingTestUtils;
import io.quarkus.test.QuarkusDevModeTest;

public class ContinuousTestingMutationTest {

    private static final String ENABLED = "quarkus.mutation-testing.enabled";

    private static final Duration LONGER_THAN_THE_RUN = Duration.ofMinutes(3);

    private static final Path REPORTS = reports();

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addClass(GreetingResource.class))
            .withTestArchive(jar -> jar.addClass(GreetingET.class))
            .setBuildSystemProperty("quarkus.test.continuous-testing", "enabled")
            .setBuildSystemProperty("quarkus.test.display-test-output", "true")
            .setBuildSystemProperty("quarkus.console.basic", "true")
            .setBuildSystemProperty("quarkus.console.disable-input", "true")
            .setBuildSystemProperty("quarkus.mutation-testing.report.directory", REPORTS.toString())
            .setBuildSystemProperty("quarkus.mutation-testing.continuous-testing.enabled", "true")
            .setBuildSystemProperty("quarkus.http.test-port", "0");

    @Test
    public void mutantsOfAChangedClassRunInTheBackgroundAfterContinuousTestingPasses() {
        ContinuousTestingTestUtils utils = new ContinuousTestingTestUtils();
        utils.waitForNextCompletion();

        Path reportFile = REPORTS.resolve("mutations.tsv");
        assertThat(reportFile).doesNotExist();

        devMode.modifySourceFile(GreetingResource.class, source -> source.replace("Hello ", "Hi "));

        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> {
            assertThat(reportFile).isRegularFile();
            List<Entry> entries = MutationReport.read(reportFile);
            assertThat(entry(entries, "greet")).satisfies(entry -> {
                assertThat(entry.status()).isEqualTo(Status.KILLED);
                assertThat(entry.detail()).endsWith("GreetingET#aBlankNameIsRejected()");
            });
            assertThat(entry(entries, "farewell")).satisfies(entry -> assertThat(entry.status()).isEqualTo(Status.NO_COVERAGE));
        });
        await().atMost(LONGER_THAN_THE_RUN).untilAsserted(() -> {
            assertThat(System.getProperty(ENABLED)).isNull();
            assertThat(System.getProperty(MutantInvocations.ONLY_MUTANT_PROPERTY)).isNull();
            assertThat(System.getProperty(MutantInvocations.ONLY_CLASSES_PROPERTY)).isNull();
            assertThat(System.getProperty("quarkus.mutation-testing.time-budget")).isNull();
        });
    }

    private static Entry entry(List<Entry> entries, String methodName) {
        return entries.stream()
                .filter(entry -> methodName.equals(entry.mutant().methodName()))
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

    private static Path reports() {
        try {
            return Files.createTempDirectory("mutation-testing-ct");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
