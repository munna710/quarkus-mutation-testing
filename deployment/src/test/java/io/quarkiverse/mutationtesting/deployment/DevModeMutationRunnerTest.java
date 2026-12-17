package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;

import io.quarkiverse.mutationtesting.deployment.DevModeMutationRunner.ContinuousTestingSettings;
import io.quarkus.deployment.console.ConsoleCommand;
import io.quarkus.deployment.dev.ClassScanResult;
import io.quarkus.deployment.dev.testing.TestClassResult;
import io.quarkus.deployment.dev.testing.TestResult;
import io.quarkus.deployment.dev.testing.TestRunResults;

class DevModeMutationRunnerTest {

    private static final String ORDER_SERVICE = "com.acme.OrderService";
    private static final String PAYMENT_SERVICE = "com.acme.PaymentService";
    private static final String ORDER_TEST = "com.acme.OrderServiceTest";

    private static final ContinuousTestingSettings ENABLED = new ContinuousTestingSettings(
            true, Duration.ofSeconds(30), Set.of(ORDER_SERVICE, PAYMENT_SERVICE));

    @Test
    void selectsChangedAndAddedSwitchableClassesWhenTestsPass() {
        ClassScanResult scan = new ClassScanResult();
        scan.addChangedClass(Path.of("classes"), Path.of("classes/com/acme/OrderService.class"));
        scan.addAddedClass(Path.of("classes"), Path.of("classes/com/acme/PaymentService.class"));
        scan.addChangedClass(Path.of("classes"), Path.of("classes/com/acme/OrderServiceTest.class"));
        TestRunResults results = new TestRunResults(1L, scan, false, 0L, 10L, Map.of());

        assertThat(DevModeMutationRunner.classesToMutate(results, ENABLED, false, false))
                .containsExactlyInAnyOrder(ORDER_SERVICE, PAYMENT_SERVICE);
    }

    @Test
    void skipsWhenContinuousTestingMutationRunIsDisabled() {
        ContinuousTestingSettings disabled = new ContinuousTestingSettings(false, Duration.ofSeconds(30),
                Set.of(ORDER_SERVICE));
        TestRunResults results = new TestRunResults(1L, changed(ORDER_SERVICE), false, 0L, 10L, Map.of());

        assertThat(DevModeMutationRunner.classesToMutate(results, disabled, false, false)).isEmpty();
    }

    @Test
    void skipsWhenTestsFailed() {
        TestResult failure = new TestResult("fails()", ORDER_TEST, List.of(),
                UniqueId.forEngine("junit-jupiter"), TestExecutionResult.failed(new AssertionError("boom")),
                List.of(), true, 1L, 5L, true);
        TestClassResult classResult = new TestClassResult(ORDER_TEST, List.of(), List.of(failure), List.of(), 1L);
        TestRunResults results = new TestRunResults(1L, changed(ORDER_SERVICE), false, 0L, 10L,
                Map.of(ORDER_TEST, classResult));

        assertThat(DevModeMutationRunner.classesToMutate(results, ENABLED, false, false)).isEmpty();
    }

    @Test
    void skipsWhenOnlyNonSwitchableOrTestClassesChanged() {
        TestRunResults results = new TestRunResults(1L, changed(ORDER_TEST), false, 0L, 10L, Map.of());

        assertThat(DevModeMutationRunner.classesToMutate(results, ENABLED, false, false)).isEmpty();
    }

    @Test
    void skipsWhenAMutationRunIsAlreadyActive() {
        TestRunResults results = new TestRunResults(1L, changed(ORDER_SERVICE), false, 0L, 10L, Map.of());

        assertThat(DevModeMutationRunner.classesToMutate(results, ENABLED, true, false)).isEmpty();
        assertThat(DevModeMutationRunner.classesToMutate(results, ENABLED, false, true)).isEmpty();
    }

    @Test
    void consoleCommandUsesKeyM() {
        ConsoleCommand command = MutationTestingDevUIProcessor.consoleCommand();

        assertThat(command.getKey()).isEqualTo('m');
        assertThat(command.getDescription()).isNotBlank();
        assertThat(command.getRunnable()).isNotNull();
    }

    private static ClassScanResult changed(String className) {
        ClassScanResult scan = new ClassScanResult();
        scan.addChangedClass(Path.of("classes"), Path.of("classes", className.replace('.', '/') + ".class"));
        return scan;
    }
}
