package io.quarkiverse.mutationtesting.runtime;

import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Build time configuration of the mutation testing extension.
 */
@ConfigMapping(prefix = "quarkus.mutation-testing")
@ConfigRoot(phase = ConfigPhase.BUILD_TIME)
public interface MutationTestingBuildTimeConfig {

    /**
     * Whether the tests are repeated with every annotation mutant of the application.
     * <p>
     * When it is set, every {@code @QuarkusTest} class runs once more for each mutant that its tests reach,
     * in the same run of the tests and without starting the application again. A test that fails with a
     * mutant kills it and does not fail the build. The result is written to
     * {@code mutation-testing/mutations.tsv} in the build directory and summed up at the end of the run.
     * <p>
     * It only has an effect on the tests, so it can be set for a profile, on the command line or by an
     * environment variable.
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * The annotation mutant to apply during augmentation, written as
     * {@code <fully qualified class>#<method>:<fully qualified annotation>}.
     * The annotation is removed from that method before the CDI container and the other
     * extensions process the application classes.
     */
    Optional<String> annotationMutant();
}
