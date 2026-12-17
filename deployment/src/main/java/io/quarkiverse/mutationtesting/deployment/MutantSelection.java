package io.quarkiverse.mutationtesting.deployment;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig.Scope;

/**
 * Which of the annotation mutants of the application are tried.
 *
 * @param includeClasses the classes that are mutated, every class when empty
 * @param excludeClasses the classes that are not mutated, whatever is included
 * @param onlyClasses when present, restricts mutation to these top-level classes
 */
record MutantSelection(boolean security, boolean transaction, boolean validation, List<String> includeClasses,
        List<String> excludeClasses, Optional<Set<String>> onlyClasses) {

    MutantSelection(boolean security, boolean transaction, boolean validation, List<String> includeClasses,
            List<String> excludeClasses) {
        this(security, transaction, validation, includeClasses, excludeClasses, Optional.empty());
    }

    static MutantSelection everything() {
        return new MutantSelection(true, true, true, List.of(), List.of(), Optional.empty());
    }

    /**
     * Whether the annotations of the given class are mutated.
     */
    boolean selects(String className) {
        if (onlyClasses.isPresent() && !onlyClasses.get().contains(topLevelClass(className))) {
            return false;
        }
        return ClassPatterns.select(includeClasses, excludeClasses, className);
    }

    static MutantSelection of(MutationTestingBuildTimeConfig config) {
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.includeClasses().orElse(List.of()),
                config.excludeClasses().orElse(List.of()), Optional.empty());
    }

    static MutantSelection of(MutationTestingBuildTimeConfig config, Path projectDirectory) {
        Optional<Set<String>> onlyClasses = config.scope() == Scope.CHANGED
                ? Optional.of(ChangedClasses.find(projectDirectory, config.changed().base()))
                : Optional.empty();
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.includeClasses().orElse(List.of()),
                config.excludeClasses().orElse(List.of()), onlyClasses);
    }

    private static String topLevelClass(String className) {
        int packageEnd = className.lastIndexOf('.');
        int nested = className.indexOf('$', packageEnd + 1);
        return nested < 0 ? className : className.substring(0, nested);
    }
}
