package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.mutationtesting.deployment.MutantDetails.SourceLocation;
import io.quarkiverse.mutationtesting.deployment.MutantDetails.TestClassLocation;
import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Status;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkiverse.mutationtesting.test.discovery.OrderService;

class MutantDetailsTest {

    private static final Mutant CANCEL = new Mutant(OrderService.class.getName(), "cancel", "(Ljava/lang/String;)V",
            "jakarta.annotation.security.RolesAllowed", ActiveMutant.ON_METHOD);

    @Test
    void resolvesSourceLocationAndReachingTestsFromCoverage(@TempDir Path tempDir) throws IOException {
        Path projectDir = tempDir.resolve("project");
        Path reportDir = projectDir.resolve("target/mutation-testing");
        Path serviceSource = projectDir
                .resolve("src/main/java/io/quarkiverse/mutationtesting/test/discovery/OrderService.java");
        Path testSource = projectDir.resolve("src/test/java/com/acme/OrderFlowTest.java");
        Files.createDirectories(serviceSource.getParent());
        Files.createDirectories(testSource.getParent());
        Files.writeString(serviceSource, "class OrderService {}", StandardCharsets.UTF_8);
        Files.writeString(testSource, "class OrderFlowTest {}", StandardCharsets.UTF_8);

        Files.createDirectories(reportDir);
        Files.writeString(reportDir.resolve("coverage.tsv"),
                "com.acme.OrderFlowTest$Nested\t" + CANCEL.method() + "\tcom.acme.OrderFlowTest$Nested#lists()\n",
                StandardCharsets.UTF_8);
        MutationReport.write(reportDir.resolve("mutations.tsv"),
                List.of(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderFlowTest$Nested")));

        byte[] classBytes = orderServiceBytes();
        MutantDetails details = MutantDetails.find(mutants(), reportDir, projectDir,
                name -> OrderService.class.getName().equals(name) ? classBytes : null, CANCEL.name());

        assertThat(details).isNotNull();
        assertThat(details.name()).isEqualTo(CANCEL.name());
        assertThat(details.annotation()).isEqualTo("jakarta.annotation.security.RolesAllowed");
        assertThat(details.result()).isEqualTo("SURVIVED");
        assertThat(details.detail()).isEqualTo("com.acme.OrderFlowTest$Nested");
        assertThat(details.sourceLocation()).satisfies(location -> {
            assertThat(location.file())
                    .isEqualTo("src/main/java/io/quarkiverse/mutationtesting/test/discovery/OrderService.java");
            assertThat(location.line()).isGreaterThan(1);
        });
        assertThat(details.reachingTests()).containsExactly(
                new TestClassLocation("com.acme.OrderFlowTest$Nested", "src/test/java/com/acme/OrderFlowTest.java"));
    }

    @Test
    void fallsBackToReportDetailAndPackagePathsWhenFilesAreNotOnDisk(@TempDir Path tempDir) throws IOException {
        Path reportDir = tempDir.resolve("reports");
        MutationReport.write(reportDir.resolve("mutations.tsv"),
                List.of(new Entry(CANCEL, Status.SURVIVED, "com.acme.OrderTest; com.acme.OrderFlowTest")));

        MutantDetails details = MutantDetails.find(mutants(), reportDir, tempDir, ignored -> null, CANCEL.name());

        assertThat(details).isNotNull();
        assertThat(details.sourceLocation())
                .isEqualTo(new SourceLocation("io/quarkiverse/mutationtesting/test/discovery/OrderService.java", 1));
        assertThat(details.reachingTests()).containsExactly(
                new TestClassLocation("com.acme.OrderFlowTest", "com/acme/OrderFlowTest.java"),
                new TestClassLocation("com.acme.OrderTest", "com/acme/OrderTest.java"));
    }

    @Test
    void returnsNullForUnknownMutant(@TempDir Path tempDir) {
        assertThat(MutantDetails.find(mutants(), tempDir, tempDir, ignored -> null, "missing")).isNull();
    }

    private static Map<Mutant, Switchability> mutants() {
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        mutants.put(CANCEL, Switchability.SWITCHABLE);
        return mutants;
    }

    private static byte[] orderServiceBytes() throws IOException {
        try (InputStream in = OrderService.class.getResourceAsStream("OrderService.class")) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }
}
