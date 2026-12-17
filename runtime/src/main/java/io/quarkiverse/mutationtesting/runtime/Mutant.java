package io.quarkiverse.mutationtesting.runtime;

/**
 * One annotation removed from one method, or from one parameter of a method.
 *
 * @param className the binary name of the class that declares the method
 * @param methodDescriptor the descriptor of the method, which tells overloads apart
 * @param annotation the fully qualified name of the removed annotation
 * @param parameterIndex the index of the parameter, or {@link ActiveMutant#ON_METHOD} for the method itself
 */
public record Mutant(String className, String methodName, String methodDescriptor, String annotation,
        int parameterIndex) {

    /**
     * The method the way {@link MutantCoverage} names it when it records that a test reached it.
     */
    public String method() {
        return className + "#" + methodName;
    }

    /**
     * The name {@link ActiveMutant} reads to switch this mutant on.
     */
    public String name() {
        return method() + ":" + annotation + (parameterIndex == ActiveMutant.ON_METHOD ? "" : "@" + parameterIndex);
    }
}
