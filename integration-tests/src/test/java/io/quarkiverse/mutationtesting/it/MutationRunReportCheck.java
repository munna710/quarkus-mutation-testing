package io.quarkiverse.mutationtesting.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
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

    private static final String RESOURCE = "io.quarkiverse.mutationtesting.it.MutationTestingResource#";

    private static final String RESOURCE_TEST = "io.quarkiverse.mutationtesting.it.MutationTestingResourceTest#";

    private static final String SECURITY_TEST = "io.quarkiverse.mutationtesting.it.MutationTestingSecurityTest#";

    @Test
    void everyMutantOfTheSampleApplicationIsKilledByTheTestWrittenForIt() throws IOException {
        assertThat(MutationReport.read(Path.of(System.getProperty(REPORT_PROPERTY))))
                .extracting(entry -> entry.mutant().name(), Entry::status, Entry::detail)
                .containsExactly(
                        tuple(RESOURCE + "admin:jakarta.annotation.security.RolesAllowed", Status.KILLED,
                                SECURITY_TEST + "testAdminForbiddenForOtherRole()"),
                        tuple(RESOURCE + "greet:jakarta.validation.constraints.NotBlank@0", Status.KILLED,
                                RESOURCE_TEST + "testGreetRejectsBlankName()"),
                        tuple(RESOURCE + "insideTransaction:jakarta.transaction.Transactional", Status.KILLED,
                                RESOURCE_TEST + "testMethodRunsInsideTransaction()"));
    }
}
