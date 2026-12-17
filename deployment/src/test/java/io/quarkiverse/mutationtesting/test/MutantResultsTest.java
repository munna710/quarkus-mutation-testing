package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.MutantResults;

public class MutantResultsTest {

    private static final String MUTANT = "org.acme.Ledger#save:jakarta.transaction.Transactional";

    /**
     * The session listener of Quarkus releases the configuration of the class loader when a session
     * closes, which would break the Quarkus tests that run after this one in the same JVM.
     */
    private static final LauncherConfig WITHOUT_SESSION_LISTENERS = LauncherConfig.builder()
            .enableLauncherSessionListenerAutoRegistration(false).build();

    Path results;

    @BeforeEach
    public void recordResults() throws IOException {
        results = Files.createTempDirectory("mutant-results").resolve("results.txt");
        System.setProperty(MutantResults.FILE_PROPERTY, results.toString());
    }

    @AfterEach
    public void stopRecording() throws IOException {
        System.clearProperty(MutantResults.FILE_PROPERTY);
        Files.deleteIfExists(results);
        Files.deleteIfExists(results.getParent());
    }

    @Test
    public void everyTestIsRecordedWithTheMutantThatWasActive() throws IOException {
        run(SwitchingCase.class);

        assertThat(withoutTime(Files.readAllLines(results))).containsExactlyInAnyOrder(
                MUTANT + "\t" + SwitchingCase.class.getName() + "\tpasses\tSUCCESSFUL",
                MUTANT + "\t" + SwitchingCase.class.getName() + "\tnotices\tFAILED",
                MUTANT + "\t" + SwitchingCase.Inner.class.getName() + "\tnoticesToo\tFAILED");
    }

    @Test
    public void testClassThatCannotStartIsRecordedAsFailed() throws IOException {
        run(BrokenCase.class);

        assertThat(withoutTime(Files.readAllLines(results)))
                .containsExactly("\t" + BrokenCase.class.getName() + "\t\tFAILED");
    }

    private static void run(Class<?> testClass) {
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS)
                .execute(LauncherDiscoveryRequestBuilder.request().selectors(selectClass(testClass)).build());
    }

    private static List<String> withoutTime(List<String> lines) {
        return lines.stream().map(line -> line.substring(0, line.lastIndexOf('\t'))).toList();
    }

    static class SwitchingCase {

        @BeforeAll
        static void switchMutantOn() {
            System.setProperty(ActiveMutant.PROPERTY, MUTANT);
        }

        @AfterAll
        static void switchMutantOff() {
            System.clearProperty(ActiveMutant.PROPERTY);
        }

        @Test
        void passes() {
        }

        @Test
        void notices() {
            fail("noticed the mutant");
        }

        @Nested
        class Inner {

            @Test
            void noticesToo() {
                fail("noticed the mutant");
            }
        }
    }

    static class BrokenCase {

        @BeforeAll
        static void cannotStart() {
            throw new IllegalStateException("cannot start");
        }

        @Test
        void neverRuns() {
        }
    }
}
