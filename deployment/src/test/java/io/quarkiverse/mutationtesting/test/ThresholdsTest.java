package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.Thresholds;

class ThresholdsTest {

    @Test
    void theRunFailsWhenFewerOfTheMutantsThatWereDecidedWereKilledThanAskedFor() {
        List<Entry> entries = entries(Status.KILLED, Status.KILLED, Status.KILLED, Status.SURVIVED, Status.UNDECIDED,
                Status.NO_COVERAGE, Status.NOT_RUN, Status.NOT_SWITCHED);

        assertThat(new Thresholds(76, false).failure(entries)).contains(
                "Mutation testing: 3 of the 4 mutants that the tests decided were killed (75%), and"
                        + " quarkus.mutation-testing.fail-under is 76.");
        assertThat(new Thresholds(75, false).failure(entries)).isEmpty();
    }

    @Test
    void aRunThatDecidedNoMutantIsNotBelowAnyShare() {
        List<Entry> entries = entries(Status.UNDECIDED, Status.NO_COVERAGE, Status.NOT_RUN, Status.NOT_SWITCHED,
                Status.SUPPRESSED);

        assertThat(new Thresholds(100, false).failure(entries)).isEmpty();
    }

    @Test
    void aMutantThatNoTestReachesFailsTheRunOnlyWhenThatIsAskedFor() {
        List<Entry> entries = entries(Status.KILLED, Status.NO_COVERAGE, Status.NO_COVERAGE, Status.NOT_SWITCHED);

        assertThat(new Thresholds(Thresholds.NONE, true).failure(entries)).contains(
                "Mutation testing: no test reaches 2 of the mutants, and"
                        + " quarkus.mutation-testing.fail-on-uncovered is set.");
        assertThat(new Thresholds(100, false).failure(entries)).isEmpty();
    }

    @Test
    void aRunThatFailsForBothReasonsNamesBoth() {
        List<Entry> entries = entries(Status.KILLED, Status.SURVIVED, Status.NO_COVERAGE);

        assertThat(new Thresholds(80, true).failure(entries)).contains(
                "Mutation testing: 1 of the 2 mutants that the tests decided were killed (50%), and"
                        + " quarkus.mutation-testing.fail-under is 80."
                        + " No test reaches 1 of the mutants, and quarkus.mutation-testing.fail-on-uncovered is set.");
    }

    private static List<Entry> entries(Status... statuses) {
        List<Entry> entries = new ArrayList<>();
        for (Status status : statuses) {
            entries.add(new Entry(new Mutant("com.acme.OrderService", "method" + entries.size(), "()V",
                    "jakarta.transaction.Transactional", ActiveMutant.ON_METHOD), status, ""));
        }
        return entries;
    }
}
