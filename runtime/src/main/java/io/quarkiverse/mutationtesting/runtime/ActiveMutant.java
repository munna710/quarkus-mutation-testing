package io.quarkiverse.mutationtesting.runtime;

import java.util.Set;

/**
 * The annotation mutant that is switched on in the running application, if any.
 * <p>
 * It is kept in a system property, written as
 * {@code <fully qualified class>#<method>:<fully qualified annotation>}, so that the code that runs the
 * tests can switch a mutant on and off without sharing a class loader with the application.
 */
public final class ActiveMutant {

    public static final String PROPERTY = "io.quarkiverse.mutationtesting.active-mutant";

    private ActiveMutant() {
    }

    /**
     * Whether the active mutant removes one of the given annotations from the given method.
     */
    public static boolean isAnyOf(String className, String methodName, Set<String> annotationNames) {
        String active = System.getProperty(PROPERTY);
        if (active == null) {
            return false;
        }
        String method = className + "#" + methodName + ":";
        return active.startsWith(method) && annotationNames.contains(active.substring(method.length()));
    }
}
