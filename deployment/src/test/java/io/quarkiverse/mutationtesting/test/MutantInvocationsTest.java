package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.MutationRun;
import io.quarkiverse.mutationtesting.runtime.Switchability;

public class MutantInvocationsTest {

    static final String REPORT = "target/mutant-invocations-test/mutations.tsv";

    private static final Mutant SAVE = new Mutant("org.acme.Ledger", "save", "()V", "jakarta.transaction.Transactional",
            ActiveMutant.ON_METHOD);

    /**
     * The session listener of Quarkus releases the configuration of the class loader when a session
     * closes, which would break the Quarkus tests that run after this one in the same JVM.
     */
    private static final LauncherConfig WITHOUT_SESSION_LISTENERS = LauncherConfig.builder()
            .enableLauncherSessionListenerAutoRegistration(false).build();

    private static final List<String> REPETITIONS = new CopyOnWriteArrayList<>();

    private static Path mutantsOfTheApplication;

    @BeforeAll
    static void listTheMutantsWhereTheTestClassesFindThem() throws IOException, URISyntaxException {
        Path testClasses = Path.of(MutantInvocationsTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        mutantsOfTheApplication = testClasses.resolve(MutationReport.MUTANTS_RESOURCE);
        MutationReport.write(mutantsOfTheApplication,
                MutationReport.of(Map.of(SAVE, Switchability.SWITCHABLE)).entries());
    }

    @AfterAll
    static void removeTheMutants() throws IOException {
        Files.deleteIfExists(mutantsOfTheApplication);
    }

    @Test
    public void aMutantThatAnEarlierTestClassKilledIsNotTriedAgain() throws IOException {
        LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(FirstCase.class), selectClass(SecondCase.class))
                .configurationParameter("junit.jupiter.testclass.order.default", ClassOrderer.ClassName.class.getName())
                .build());

        assertThat(REPETITIONS).containsExactly(
                "FirstCase without a mutant",
                "FirstCase with " + SAVE.name(),
                "FirstCase without a mutant",
                "SecondCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("FirstCase#");
        });
    }

    /**
     * What a test of an application does when it calls {@code Ledger#save}, which only works inside a
     * transaction.
     */
    static void save(Class<?> testClass) {
        String mutant = System.getProperty(ActiveMutant.PROPERTY);
        REPETITIONS.add(testClass.getSimpleName() + (mutant == null ? " without a mutant" : " with " + mutant));
        try {
            Files.writeString(Path.of(System.getProperty(MutantCoverage.FILE_PROPERTY)),
                    testClass.getName() + "\t" + SAVE.method() + "\t"
                            + System.getProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY) + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (SAVE.name().equals(mutant)) {
            fail("Nothing was saved, because there was no transaction");
        }
    }

    @MutationRun(report = REPORT)
    static class FirstCase {

        @Test
        void saves() {
            save(FirstCase.class);
        }
    }

    @MutationRun(report = REPORT)
    static class SecondCase {

        @Test
        void savesToo() {
            save(SecondCase.class);
        }
    }
}
