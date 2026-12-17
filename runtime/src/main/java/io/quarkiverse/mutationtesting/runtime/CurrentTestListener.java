package io.quarkiverse.mutationtesting.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;

/**
 * Tells the application which test class is running, for {@link MutantCoverage}, and records how every
 * test ended, for {@link MutantResults}. JUnit finds this listener through the service loader whenever
 * the extension is on the test class path.
 */
public class CurrentTestListener implements TestExecutionListener {

    private final Map<String, Started> started = new ConcurrentHashMap<>();

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (!testIdentifier.isTest()) {
            return;
        }
        MethodSource source = methodOf(testIdentifier);
        if (source == null) {
            return;
        }
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, source.getClassName());
        if (MutantResults.isRecording()) {
            started.put(testIdentifier.getUniqueId(),
                    new Started(System.getProperty(ActiveMutant.PROPERTY), System.nanoTime()));
        }
    }

    @Override
    public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
        String status = testExecutionResult.getStatus().name();
        if (!testIdentifier.isTest()) {
            if (testExecutionResult.getStatus() == TestExecutionResult.Status.FAILED) {
                testIdentifier.getSource()
                        .filter(ClassSource.class::isInstance)
                        .map(ClassSource.class::cast)
                        .ifPresent(source -> MutantResults.finished(System.getProperty(ActiveMutant.PROPERTY),
                                source.getClassName(), "", status, 0));
            }
            return;
        }
        System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        Started start = started.remove(testIdentifier.getUniqueId());
        MethodSource source = methodOf(testIdentifier);
        if (start != null && source != null) {
            MutantResults.finished(start.mutant, source.getClassName(), source.getMethodName(), status,
                    (System.nanoTime() - start.nanos) / 1_000_000);
        }
    }

    private static MethodSource methodOf(TestIdentifier testIdentifier) {
        return testIdentifier.getSource()
                .filter(MethodSource.class::isInstance)
                .map(MethodSource.class::cast)
                .orElse(null);
    }

    private record Started(String mutant, long nanos) {
    }
}
