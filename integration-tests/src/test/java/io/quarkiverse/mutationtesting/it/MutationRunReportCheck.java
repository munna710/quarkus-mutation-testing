package io.quarkiverse.mutationtesting.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;

/**
 * Reads the report that the tests of this module left behind when they ran with
 * {@code quarkus.mutation-testing.enabled}. It is not a test of the application, so it only runs in the
 * Surefire execution that names the report.
 */
@EnabledIfSystemProperty(named = MutationRunReportCheck.REPORT_PROPERTY, matches = ".+")
class MutationRunReportCheck {

    static final String REPORT_PROPERTY = "mutation.report";

    private static final String PACKAGE = "io.quarkiverse.mutationtesting.it.";

    private static final String RESOURCE = PACKAGE + "MutationTestingResource#";

    private static final String VERDICTS = PACKAGE + "VerdictsResource#";

    private static final String NOT_BLANK = "jakarta.validation.constraints.NotBlank@0";

    @Test
    void everyMutantOfTheSampleApplicationEndsAsItsTestsDecide() throws IOException {
        assertThat(MutationReport.read(report()))
                .extracting(entry -> entry.mutant().name(), Entry::status, Entry::detail)
                .containsExactly(
                        tuple(PACKAGE + "Catalog#find:" + NOT_BLANK, Status.NOT_SWITCHED, "OVERLOADED_METHOD"),
                        tuple(PACKAGE + "Catalog#find:" + NOT_BLANK, Status.NOT_SWITCHED, "OVERLOADED_METHOD"),
                        tuple(RESOURCE + "admin:jakarta.annotation.security.RolesAllowed", Status.KILLED,
                                PACKAGE + "MutationTestingSecurityTest#testAdminForbiddenForOtherRole()"),
                        tuple(RESOURCE + "greet:" + NOT_BLANK, Status.KILLED,
                                PACKAGE + "MutationTestingResourceTest#testGreetRejectsBlankName()"),
                        tuple(RESOURCE + "insideTransaction:jakarta.transaction.Transactional", Status.KILLED,
                                PACKAGE + "MutationTestingResourceTest#testMethodRunsInsideTransaction()"),
                        tuple(VERDICTS + "once:" + NOT_BLANK, Status.UNDECIDED,
                                PACKAGE + "VerdictsTest#testBlankNameIsRejectedOnce()"),
                        tuple(VERDICTS + "unchecked:jakarta.annotation.security.RolesAllowed", Status.SURVIVED,
                                PACKAGE + "VerdictsTest"),
                        tuple(VERDICTS + "untested:jakarta.transaction.Transactional", Status.NO_COVERAGE, ""));
    }

    @Test
    void theTestThatDoesNotPassTwiceInTheSameApplicationIsNamed() throws IOException {
        assertThat(Files.readAllLines(report().resolveSibling("non-repeatable-tests.txt")))
                .containsExactly(PACKAGE + "VerdictsTest#testBlankNameIsRejectedOnce()");
    }

    private static Path report() {
        return Path.of(System.getProperty(REPORT_PROPERTY));
    }
}
