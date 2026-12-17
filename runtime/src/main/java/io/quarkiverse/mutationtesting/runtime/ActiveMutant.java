package io.quarkiverse.mutationtesting.runtime;

import java.util.Set;

/**
 * The annotation mutant that is switched on in the running application, if any.
 * <p>
 * It is kept in a system property, written as
 * {@code <fully qualified class>#<method>:<fully qualified annotation>} for an annotation of a method and with
 * {@code @<parameter index>} at the end for an annotation of a parameter, so that the code that runs the
 * tests can switch a mutant on and off without sharing a class loader with the application. An environment
 * variable does the same for a whole run of the tests, when the mutant stays on from start to end.
 */
public final class ActiveMutant {

    public static final String PROPERTY = "io.quarkiverse.mutationtesting.active-mutant";

    public static final String ENVIRONMENT_VARIABLE = "QUARKUS_MUTATION_TESTING_ACTIVE_MUTANT";

    public static final int ON_METHOD = -1;

    private ActiveMutant() {
    }

    /**
     * The active mutant, or {@code null} when none is switched on.
     */
    public static String current() {
        return System.getProperty(PROPERTY, System.getenv(ENVIRONMENT_VARIABLE));
    }

    /**
     * Whether the active mutant removes one of the given annotations from the given method.
     */
    public static boolean isAnyOf(String className, String methodName, Set<String> annotationNames) {
        String removed = annotationRemovedFrom(className, methodName, ON_METHOD);
        return removed != null && annotationNames.contains(removed);
    }

    /**
     * The annotation that the active mutant removes from the given method, or from one of its parameters,
     * or {@code null} when the active mutant is about something else.
     *
     * @param parameterIndex the index of the parameter, or {@link #ON_METHOD} for the method itself
     */
    public static String annotationRemovedFrom(String className, String methodName, int parameterIndex) {
        String active = current();
        if (active == null) {
            return null;
        }
        String method = className + "#" + methodName + ":";
        if (!active.startsWith(method)) {
            return null;
        }
        String annotation = active.substring(method.length());
        int at = annotation.lastIndexOf('@');
        if (parameterIndex == ON_METHOD) {
            return at < 0 ? annotation : null;
        }
        return at >= 0 && annotation.substring(at + 1).equals(String.valueOf(parameterIndex))
                ? annotation.substring(0, at)
                : null;
    }
}
