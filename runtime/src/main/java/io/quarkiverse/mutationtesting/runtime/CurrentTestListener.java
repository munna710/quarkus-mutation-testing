package io.quarkiverse.mutationtesting.runtime;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;

/**
 * Tells the application which test class is running, for {@link MutantCoverage}. JUnit finds this
 * listener through the service loader whenever the extension is on the test class path.
 */
public class CurrentTestListener implements TestExecutionListener {

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (testIdentifier.isTest()) {
            testIdentifier.getSource()
                    .filter(MethodSource.class::isInstance)
                    .map(MethodSource.class::cast)
                    .ifPresent(source -> System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, source.getClassName()));
        }
    }

    @Override
    public void executionFinished(TestIdentifier testIdentifier, TestExecutionResult testExecutionResult) {
        if (testIdentifier.isTest()) {
            System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        }
    }
}
