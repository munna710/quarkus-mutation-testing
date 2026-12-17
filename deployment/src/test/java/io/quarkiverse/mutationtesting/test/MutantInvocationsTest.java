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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkiverse.mutationtesting.runtime.MutantInvocations;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.MutationRun;
import io.quarkiverse.mutationtesting.runtime.Switchability;

public class MutantInvocationsTest {

    static final String REPORT = "target/mutant-invocations-test/mutations.tsv";

    private static final Mutant SAVE = new Mutant("org.acme.Ledger", "save", "()V", "jakarta.transaction.Transactional",
            ActiveMutant.ON_METHOD);

    private static final Mutant REFUND = new Mutant("org.acme.Ledger", "refund", "()V",
            "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD);

    private static final Mutant AUDIT = new Mutant("org.acme.Audit", "record", "()V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD);

    /**
     * The session listener of Quarkus releases the configuration of the class loader when a session
     * closes, which would break the Quarkus tests that run after this one in the same JVM.
     */
    private static final LauncherConfig WITHOUT_SESSION_LISTENERS = LauncherConfig.builder()
            .enableLauncherSessionListenerAutoRegistration(false).build();

    private static final List<String> REPETITIONS = new CopyOnWriteArrayList<>();

    private static volatile boolean killSave = true;

    private static Path mutantsOfTheApplication;

    @BeforeAll
    static void locateMutantsResource() throws URISyntaxException {
        Path testClasses = Path.of(MutantInvocationsTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        mutantsOfTheApplication = testClasses.resolve(MutationReport.MUTANTS_RESOURCE);
    }

    @BeforeEach
    void resetState() throws IOException {
        REPETITIONS.clear();
        killSave = true;
        Path report = Path.of(REPORT);
        Files.deleteIfExists(report);
        Files.deleteIfExists(report.resolveSibling("coverage.tsv"));
        Files.deleteIfExists(report.resolveSibling(MutantInvocations.NON_REPEATABLE_TESTS_FILE));
        System.clearProperty(MutantInvocations.REPORT_PROPERTY);
        System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        System.clearProperty(ActiveMutant.PROPERTY);
        System.clearProperty(MutantCoverage.FILE_PROPERTY);
    }

    private static void writeMutants(Mutant... mutants) throws IOException {
        Map<Mutant, Switchability> map = new java.util.LinkedHashMap<>();
        for (Mutant mutant : mutants) {
            map.put(mutant, Switchability.SWITCHABLE);
        }
        MutationReport.write(mutantsOfTheApplication, MutationReport.of(map).entries());
    }

    @AfterAll
    static void removeTheMutants() throws IOException {
        Files.deleteIfExists(mutantsOfTheApplication);
    }

    @Test
    public void aMutantThatAnEarlierTestClassKilledIsNotTriedAgain() throws IOException {
        writeMutants(SAVE);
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

    @Test
    public void onlyTheNamedMutantIsTriedAndUntouchedResultsArePreserved() throws IOException {
        writeMutants(SAVE, REFUND);
        Path report = Path.of(REPORT);
        MutationReport.write(report, List.of(
                new Entry(SAVE, Status.KILLED, "OldTest#old()"),
                new Entry(REFUND, Status.SURVIVED, "com.acme.OldTest")));

        killSave = false;
        System.setProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, SAVE.name());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(BothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "BothMethodsCase without a mutant",
                "BothMethodsCase with " + SAVE.name(),
                "BothMethodsCase without a mutant");
        assertThat(MutationReport.read(report)).containsExactly(
                new Entry(SAVE, Status.SURVIVED, BothMethodsCase.class.getName()),
                new Entry(REFUND, Status.SURVIVED, "com.acme.OldTest"));
    }

    @Test
    public void runningOneMutantWithoutAnExistingReportOnlyRecordsThatMutant() throws IOException {
        writeMutants(SAVE, REFUND);
        System.setProperty(MutantInvocations.ONLY_MUTANT_PROPERTY, SAVE.name());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(BothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_MUTANT_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "BothMethodsCase without a mutant",
                "BothMethodsCase with " + SAVE.name(),
                "BothMethodsCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("BothMethodsCase#");
        });
    }

    @Test
    public void onlyMutantsOfTheNamedClassesAreTriedAndUntouchedResultsArePreserved() throws IOException {
        writeMutants(SAVE, AUDIT);
        Path report = Path.of(REPORT);
        MutationReport.write(report, List.of(
                new Entry(SAVE, Status.KILLED, "OldTest#old()"),
                new Entry(AUDIT, Status.SURVIVED, "com.acme.OldAuditTest")));

        killSave = false;
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(LedgerAndAuditCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "LedgerAndAuditCase without a mutant",
                "LedgerAndAuditCase with " + SAVE.name(),
                "LedgerAndAuditCase without a mutant");
        assertThat(MutationReport.read(report)).containsExactly(
                new Entry(SAVE, Status.SURVIVED, LedgerAndAuditCase.class.getName()),
                new Entry(AUDIT, Status.SURVIVED, "com.acme.OldAuditTest"));
    }

    @Test
    public void runningSelectedClassesWithoutAnExistingReportOnlyRecordsThoseClasses() throws IOException {
        writeMutants(SAVE, AUDIT);
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(LedgerAndAuditCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly(
                "LedgerAndAuditCase without a mutant",
                "LedgerAndAuditCase with " + SAVE.name(),
                "LedgerAndAuditCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).singleElement().satisfies(entry -> {
            assertThat(entry).extracting(Entry::mutant, Entry::status).containsExactly(SAVE, Status.KILLED);
            assertThat(entry.detail()).contains("LedgerAndAuditCase#");
        });
    }

    @Test
    public void timeBudgetLimitsASelectedClassesRun() throws IOException {
        writeMutants(SAVE, REFUND, AUDIT);
        System.setProperty(MutantInvocations.ONLY_CLASSES_PROPERTY, SAVE.className());
        try {
            LauncherFactory.create(WITHOUT_SESSION_LISTENERS).execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(TimedBothMethodsCase.class))
                    .build());
        } finally {
            System.clearProperty(MutantInvocations.ONLY_CLASSES_PROPERTY);
        }

        assertThat(REPETITIONS).containsExactly("TimedBothMethodsCase without a mutant");
        assertThat(MutationReport.read(Path.of(REPORT))).containsExactly(
                new Entry(SAVE, Status.NOT_RUN, TimedBothMethodsCase.class.getName()),
                new Entry(REFUND, Status.NOT_RUN, TimedBothMethodsCase.class.getName()));
    }

    /**
     * What a test of an application does when it calls {@code Ledger#save}, which only works inside a
     * transaction.
     */
    static void save(Class<?> testClass) {
        call(testClass, SAVE);
    }

    static void call(Class<?> testClass, Mutant... reached) {
        String mutant = System.getProperty(ActiveMutant.PROPERTY);
        REPETITIONS.add(testClass.getSimpleName() + (mutant == null ? " without a mutant" : " with " + mutant));
        try {
            for (Mutant target : reached) {
                Files.writeString(Path.of(System.getProperty(MutantCoverage.FILE_PROPERTY)),
                        testClass.getName() + "\t" + target.method() + "\t"
                                + System.getProperty(MutantCoverage.CURRENT_TEST_NAME_PROPERTY) + System.lineSeparator(),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (killSave && SAVE.name().equals(mutant)) {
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

    @MutationRun(report = REPORT)
    static class BothMethodsCase {

        @Test
        void savesAndRefunds() {
            call(BothMethodsCase.class, SAVE, REFUND);
        }
    }

    @MutationRun(report = REPORT, timeBudgetMillis = 0)
    static class TimedBothMethodsCase {

        @Test
        void savesAndRefunds() {
            call(TimedBothMethodsCase.class, SAVE, REFUND);
        }
    }

    @MutationRun(report = REPORT)
    static class LedgerAndAuditCase {

        @Test
        void savesAndAudits() {
            call(LedgerAndAuditCase.class, SAVE, AUDIT);
        }
    }
}
