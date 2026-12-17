package io.quarkiverse.mutationtesting.deployment;

import java.util.List;

import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;

/**
 * Which of the annotation mutants of the application are tried.
 *
 * @param includeClasses the classes that are mutated, every class when empty
 * @param excludeClasses the classes that are not mutated, whatever is included
 */
record MutantSelection(boolean security, boolean transaction, boolean validation, List<String> includeClasses,
        List<String> excludeClasses) {

    static MutantSelection everything() {
        return new MutantSelection(true, true, true, List.of(), List.of());
    }

    /**
     * Whether the annotations of the given class are mutated.
     */
    boolean selects(String className) {
        return ClassPatterns.select(includeClasses, excludeClasses, className);
    }

    static MutantSelection of(MutationTestingBuildTimeConfig config) {
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.includeClasses().orElse(List.of()),
                config.excludeClasses().orElse(List.of()));
    }
}
