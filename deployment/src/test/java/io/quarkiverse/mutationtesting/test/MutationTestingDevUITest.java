package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.test.discovery.OrderService;
import io.quarkus.devui.tests.DevUIJsonRPCTest;
import io.quarkus.test.QuarkusDevModeTest;

public class MutationTestingDevUITest extends DevUIJsonRPCTest {

    private static final Path REPORTS = reports();

    private static final String CANCELS = "com.acme.OrderServiceTest#onlyAnAdministratorCancels()";

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar.addClass(OrderService.class).addAsResource(
                    new StringAsset("quarkus.mutation-testing.report.directory=" + REPORTS + "\n"),
                    "application.properties"));

    public MutationTestingDevUITest() {
        super("quarkus-mutation-testing");
    }

    @Test
    public void theMutantsOfTheApplicationAreListedWithWhatTheLastRunFoundOut() throws Exception {
        Map<String, Object> beforeAnyRun = executeJsonRPCMethod(Map.class, "getMutants");

        assertThat(beforeAnyRun.get("writtenAt")).isNull();
        assertThat(resultsByMethod(beforeAnyRun)).containsExactly("cancel=null", "find=NOT_SWITCHED", "save=null",
                "save=null", "save=null");

        MutationReport.write(REPORTS.resolve("mutations.tsv"), List.of(new Entry(
                new Mutant(OrderService.class.getName(), "cancel", "(Ljava/lang/String;)V",
                        "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD),
                Status.KILLED, CANCELS)));
        Map<String, Object> afterARun = executeJsonRPCMethod(Map.class, "getMutants");

        assertThat(afterARun.get("writtenAt")).isNotNull();
        assertThat(resultsByMethod(afterARun)).containsExactly("cancel=KILLED", "find=NOT_SWITCHED", "save=null",
                "save=null", "save=null");
        assertThat(mutants(afterARun).get(0).get("detail")).isEqualTo(CANCELS);
    }

    @AfterAll
    static void deleteTheReports() throws IOException {
        Files.deleteIfExists(REPORTS.resolve("mutations.tsv"));
        Files.deleteIfExists(REPORTS);
    }

    private static List<String> resultsByMethod(Map<String, Object> lastRun) {
        List<String> results = new ArrayList<>();
        for (Map<String, Object> mutant : mutants(lastRun)) {
            results.add(mutant.get("methodName") + "=" + mutant.get("result"));
        }
        return results;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mutants(Map<String, Object> lastRun) {
        return (List<Map<String, Object>>) lastRun.get("mutants");
    }

    private static Path reports() {
        try {
            return Files.createTempDirectory("mutation-testing-dev-ui");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
