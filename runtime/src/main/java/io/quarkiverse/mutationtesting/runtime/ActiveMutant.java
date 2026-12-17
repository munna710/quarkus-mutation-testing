package io.quarkiverse.mutationtesting.runtime;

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

    public static boolean is(String className, String methodName, String annotationName) {
        String active = System.getProperty(PROPERTY);
        return active != null && active.equals(className + "#" + methodName + ":" + annotationName);
    }
}
