package io.quarkiverse.mutationtesting.runtime;

import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;

/**
 * Build time configuration of the mutation testing extension.
 */
@ConfigMapping(prefix = "quarkus.mutation-testing")
@ConfigRoot(phase = ConfigPhase.BUILD_TIME)
public interface MutationTestingBuildTimeConfig {

    /**
     * The annotation mutant to apply during augmentation, written as
     * {@code <fully qualified class>#<method>:<fully qualified annotation>}.
     * The annotation is removed from that method before the CDI container and the other
     * extensions process the application classes.
     */
    Optional<String> annotationMutant();
}
