package io.quarkiverse.mutationtesting.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

/**
 * Reads the report that the tests of this module left behind when they ran with
 * {@code quarkus.mutation-testing.max-mutants=1} and without {@code VerdictsTest} among the test classes
 * that are repeated. It only runs in the Surefire execution that names that report, before the run without
 * a limit writes its own.
 */
@EnabledIfSystemProperty(named = MutationRunLimitCheck.REPORT_PROPERTY, matches = ".+")
class MutationRunLimitCheck {

    static final String REPORT_PROPERTY = "mutation.limited-report";

    private static final Set<Status> TRIED = Set.of(Status.KILLED, Status.SURVIVED, Status.UNDECIDED);

    @Test
    void oneMutantIsTriedByAllTheTestClassesTogetherAndTheOthersThatAreReachedAreNotRun() throws IOException {
        List<Status> statuses = MutationReport.read(Path.of(System.getProperty(REPORT_PROPERTY))).stream()
                .map(Entry::status).toList();

        assertThat(statuses).filteredOn(TRIED::contains).hasSize(1);
        assertThat(statuses).filteredOn(Status.NOT_RUN::equals).hasSize(2);
    }

    @Test
    void whatOnlyATestClassThatIsNotRepeatedReachesIsWithoutCoverage() throws IOException {
        assertThat(MutationReport.read(Path.of(System.getProperty(REPORT_PROPERTY))))
                .filteredOn(entry -> entry.mutant().className().endsWith(".VerdictsResource"))
                .extracting(entry -> entry.mutant().methodName(), Entry::status)
                .containsExactly(tuple("once", Status.NO_COVERAGE), tuple("unchecked", Status.NO_COVERAGE),
                        tuple("untested", Status.NO_COVERAGE));
    }
}
