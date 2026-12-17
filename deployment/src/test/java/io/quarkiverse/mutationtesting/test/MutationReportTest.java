package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.Switchability;

class MutationReportTest {

    private static final Mutant CANCEL = new Mutant("com.acme.OrderService", "cancel", "()V",
            "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD);

    private static final Mutant REFUND = new Mutant("com.acme.OrderService", "refund", "(Ljava/lang/String;)V",
            "jakarta.validation.constraints.NotBlank", 0);

    private static final Mutant FIND = new Mutant("com.acme.OrderService", "find", "()V",
            "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD);

    private static final String ROLLS_BACK = "com.acme.OrderTest#cancelRollsBack()";

    private static final String COUNTS = "com.acme.OrderTest#countsDeliveries(int, java.lang.String)";

    private static final String LISTS = "com.acme.OrderFlowTest$Lists#listsOrders()";

    @Test
    void aTestThatOnlyFailsWithTheMutantKillsIt() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(ROLLS_BACK, LISTS), Set.of(ROLLS_BACK), Set.of());

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.KILLED, ROLLS_BACK));
    }

    @Test
    void aMutantSurvivesWhenNoTestFailsWithItAndIsReportedWithTheTestClassesThatReachIt() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(ROLLS_BACK, COUNTS, LISTS), Set.of(), Set.of());

        assertThat(verdict)
                .isEqualTo(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderFlowTest$Lists; com.acme.OrderTest"));
    }

    @Test
    void aTestThatAlsoFailsWithoutAMutantDoesNotKill() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(COUNTS, LISTS), Set.of(COUNTS), Set.of(COUNTS));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.UNDECIDED, COUNTS));
    }

    @Test
    void aTestThatFailsWithoutAMutantDoesNotLeaveUndecidedTheMutantsItDoesNotReach() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(LISTS), Set.of(COUNTS), Set.of(COUNTS));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderFlowTest$Lists"));
    }

    @Test
    void oneReliableTestIsEnoughToKillNextToAnUnreliableOne() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(COUNTS, ROLLS_BACK), Set.of(COUNTS, ROLLS_BACK),
                Set.of(COUNTS));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.KILLED, ROLLS_BACK));
    }

    @Test
    void aSurvivorIsReportedWithTheTestClassesOfEveryClassThatRanIt() {
        MutationReport report = MutationReport.of(Map.of(CANCEL, Switchability.SWITCHABLE));

        report.add(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderTest"));
        report.add(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderFlowTest"));

        assertThat(report.entries())
                .containsExactly(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderTest; com.acme.OrderFlowTest"));
    }

    @Test
    void aMutantKilledByOneTestClassIsKilledWhateverTheOthersSay() {
        MutationReport report = MutationReport.of(Map.of(CANCEL, Switchability.SWITCHABLE));

        report.add(new Entry(CANCEL, Status.SURVIVED, ""));
        report.add(new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"));
        report.add(new Entry(CANCEL, Status.UNDECIDED, "OrderFlowTest#flaky()"));

        assertThat(report.entries()).containsExactly(new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"));
    }

    @Test
    void anUndecidedMutantIsNotReportedAsSurvivedBecauseAnotherClassSawNothing() {
        MutationReport report = MutationReport.of(Map.of(CANCEL, Switchability.SWITCHABLE));

        report.add(new Entry(CANCEL, Status.UNDECIDED, "OrderFlowTest#flaky()"));
        report.add(new Entry(CANCEL, Status.SURVIVED, ""));

        assertThat(report.entries()).containsExactly(new Entry(CANCEL, Status.UNDECIDED, "OrderFlowTest#flaky()"));
    }

    @Test
    void mutantsThatNoTestClassRanAreReportedWithTheReason() {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        mutants.put(REFUND, Switchability.SWITCHABLE);
        mutants.put(FIND, Switchability.OVERLOADED_METHOD);
        MutationReport report = MutationReport.of(mutants);

        report.add(new Entry(CANCEL, Status.SURVIVED, ""));

        assertThat(report.entries()).containsExactly(
                new Entry(CANCEL, Status.SURVIVED, ""),
                new Entry(REFUND, Status.NO_COVERAGE, ""),
                new Entry(FIND, Status.NOT_SWITCHED, "OVERLOADED_METHOD"));
    }

    @Test
    void aReportReadBackGoesOnFromWhatTheTestClassesBeforeFound(@TempDir Path directory) throws IOException {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        mutants.put(REFUND, Switchability.SWITCHABLE);
        MutationReport firstClass = MutationReport.of(mutants);
        firstClass.add(new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"));
        Path file = directory.resolve("mutations.tsv");
        MutationReport.write(file, firstClass.entries());

        MutationReport secondClass = MutationReport.of(MutationReport.read(file));
        secondClass.add(new Entry(CANCEL, Status.SURVIVED, ""));
        secondClass.add(new Entry(REFUND, Status.SURVIVED, ""));

        assertThat(secondClass.entries()).containsExactly(
                new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"),
                new Entry(REFUND, Status.SURVIVED, ""));
    }

    @Test
    void theReportIsReadBackAsItWasWritten(@TempDir Path directory) throws IOException {
        List<Entry> entries = List.of(
                new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"),
                new Entry(REFUND, Status.NO_COVERAGE, ""),
                new Entry(FIND, Status.NOT_SWITCHED, "OVERLOADED_METHOD"));
        Path file = directory.resolve("mutation-testing").resolve("mutants.tsv");

        MutationReport.write(file, entries);

        assertThat(MutationReport.read(file)).isEqualTo(entries);
    }

    @Test
    void theSummarySaysInTermsOfTheApplicationWhatEveryMutantThatWasNotKilledMeans() {
        List<Entry> entries = List.of(
                new Entry(CANCEL, Status.KILLED, ROLLS_BACK),
                new Entry(REFUND, Status.SURVIVED, "com.acme.OrderTest; com.acme.OrderFlowTest$Lists"),
                new Entry(FIND, Status.NO_COVERAGE, ""),
                new Entry(REFUND, Status.UNDECIDED, COUNTS),
                new Entry(FIND, Status.NOT_SWITCHED, "OVERLOADED_METHOD"));

        assertThat(MutationReport.summary(entries, List.of(COUNTS))).containsExactly(
                "Mutation testing: 5 mutants, 1 killed, 1 survived, 1 undecided, 1 without coverage, 0 not run,"
                        + " 1 not switched",
                "No test notices when parameter 0 of OrderService#refund is no longer @NotBlank."
                        + " Reached by: OrderTest, OrderFlowTest$Lists",
                "No test reaches OrderService#find, which is @RolesAllowed.",
                "Not decided for parameter 0 of OrderService#refund, which is @NotBlank:"
                        + " OrderTest#countsDeliveries(int, java.lang.String) also fails without a mutant.",
                "Not tried for OrderService#find, which is @RolesAllowed:"
                        + " the class has more than one method with this name.",
                "Tests that do not pass twice in the same application and so cannot decide a mutant:"
                        + " OrderTest#countsDeliveries(int, java.lang.String)");
    }

    @Test
    void aRunThatKillsEveryMutantIsSummedUpInOneLine() {
        List<Entry> entries = List.of(new Entry(CANCEL, Status.KILLED, ROLLS_BACK));

        assertThat(MutationReport.summary(entries, List.of())).containsExactly(
                "Mutation testing: 1 mutants, 1 killed, 0 survived, 0 undecided, 0 without coverage, 0 not run,"
                        + " 0 not switched");
    }

    @Test
    void aMutantThatOneTestClassWasNotAllowedToTryIsNotRunUnlessAnotherClassKillsIt() {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        mutants.put(REFUND, Switchability.SWITCHABLE);
        MutationReport report = MutationReport.of(mutants);

        report.add(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderTest"));
        report.add(MutationReport.notRun(CANCEL, Set.of(LISTS)));
        report.add(MutationReport.notRun(REFUND, Set.of(LISTS)));
        report.add(new Entry(REFUND, Status.KILLED, ROLLS_BACK));
        report.add(MutationReport.notRun(REFUND, Set.of(COUNTS)));

        assertThat(report.entries()).containsExactly(
                new Entry(CANCEL, Status.NOT_RUN, "com.acme.OrderFlowTest$Lists"),
                new Entry(REFUND, Status.KILLED, ROLLS_BACK));
    }

    @Test
    void theMutantsThatTheLimitOfTheRunLeftOutAreCountedAndNotListedOneByOne() {
        List<Entry> entries = List.of(
                new Entry(CANCEL, Status.KILLED, ROLLS_BACK),
                new Entry(REFUND, Status.NOT_RUN, "com.acme.OrderTest"),
                new Entry(FIND, Status.NOT_RUN, "com.acme.OrderTest"));

        assertThat(MutationReport.summary(entries, List.of())).containsExactly(
                "Mutation testing: 3 mutants, 1 killed, 0 survived, 0 undecided, 0 without coverage, 2 not run,"
                        + " 0 not switched",
                "The run reached quarkus.mutation-testing.max-mutants or quarkus.mutation-testing.time-budget"
                        + " before it tried 2 of the mutants that the tests reach.");
    }

    @Test
    void suppressedMutantsKeepTheirReasonAndAppearInTheSummary() {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        mutants.put(REFUND, Switchability.SWITCHABLE);
        MutationReport report = MutationReport.of(mutants, Map.of(CANCEL, "read-only query"));

        report.add(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderTest"));
        report.add(new Entry(REFUND, Status.KILLED, ROLLS_BACK));

        assertThat(report.entries()).containsExactly(
                new Entry(CANCEL, Status.SUPPRESSED, "read-only query"),
                new Entry(REFUND, Status.KILLED, ROLLS_BACK));
        assertThat(MutationReport.summary(report.entries(), List.of())).containsExactly(
                "Mutation testing: 2 mutants, 1 killed, 0 survived, 0 undecided, 0 without coverage, 0 not run,"
                        + " 0 not switched, 1 suppressed",
                "Suppressed for OrderService#cancel, which is @Transactional: read-only query.");
    }
}
