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

    @Test
    void aTestThatOnlyFailsWithTheMutantKillsIt() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of("cancelRollsBack()"), Set.of());

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.KILLED, "cancelRollsBack()"));
    }

    @Test
    void aMutantSurvivesWhenNoTestFailsWithIt() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of(), Set.of("unrelatedAndBroken()"));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.SURVIVED, ""));
    }

    @Test
    void aTestThatAlsoFailsWithoutAMutantDoesNotKill() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of("countsDeliveries()"), Set.of("countsDeliveries()"));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.UNDECIDED, "countsDeliveries()"));
    }

    @Test
    void oneReliableTestIsEnoughToKillNextToAnUnreliableOne() {
        Entry verdict = MutationReport.verdict(CANCEL, Set.of("countsDeliveries()", "cancelRollsBack()"),
                Set.of("countsDeliveries()"));

        assertThat(verdict).isEqualTo(new Entry(CANCEL, Status.KILLED, "cancelRollsBack()"));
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
    void theSummaryCountsEveryStatusAndNamesTheMutantsThatWereNotKilled() {
        List<Entry> entries = List.of(
                new Entry(CANCEL, Status.KILLED, "OrderResourceTest#cancel()"),
                new Entry(REFUND, Status.SURVIVED, ""),
                new Entry(FIND, Status.NOT_SWITCHED, "OVERLOADED_METHOD"));

        assertThat(MutationReport.summary(entries)).containsExactly(
                "Mutation testing: 3 mutants, 1 killed, 1 survived, 0 undecided, 0 without coverage, 1 not switched",
                "  SURVIVED com.acme.OrderService#refund:jakarta.validation.constraints.NotBlank@0");
    }
}
