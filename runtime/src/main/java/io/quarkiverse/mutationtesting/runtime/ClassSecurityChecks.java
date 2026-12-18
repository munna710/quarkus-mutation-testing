package io.quarkiverse.mutationtesting.runtime;

import java.util.Map;

import io.quarkus.security.spi.runtime.SecurityCheck;

/**
 * The security check that the annotation of a class means, as Quarkus built it, for every class of the
 * application that has one. It is the check that applies to a method once its own security annotation is gone.
 */
public final class ClassSecurityChecks {

    private final Map<String, SecurityCheck> checks;

    ClassSecurityChecks(Map<String, SecurityCheck> checks) {
        this.checks = Map.copyOf(checks);
    }

    /**
     * The check of the given class, or {@code null} when the class has no security annotation.
     */
    SecurityCheck of(String className) {
        return checks.get(className);
    }
}
