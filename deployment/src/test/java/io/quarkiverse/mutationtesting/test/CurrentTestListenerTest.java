package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import io.quarkiverse.mutationtesting.runtime.MutantCoverage;

public class CurrentTestListenerTest {

    static String seenByTheTest;

    @Test
    public void runningTestClassIsKnownWhileOneOfItsTestsRuns() {
        LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(InheritingCase.class)).build();

        LauncherConfig withoutSessionListeners = LauncherConfig.builder()
                .enableLauncherSessionListenerAutoRegistration(false).build();

        LauncherFactory.create(withoutSessionListeners).execute(request);

        assertThat(seenByTheTest).isEqualTo(InheritingCase.class.getName());
        assertThat(System.getProperty(MutantCoverage.CURRENT_TEST_PROPERTY)).isNull();
    }

    static class BaseCase {

        @Test
        void remember() {
            seenByTheTest = System.getProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        }
    }

    static class InheritingCase extends BaseCase {
    }
}
