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

    private static final String PACKAGE = ".*";

    private static final String PACKAGE_AND_BELOW = ".**";

    static MutantSelection everything() {
        return new MutantSelection(true, true, true, List.of(), List.of());
    }

    /**
     * Whether the annotations of the given class are mutated. An element of the lists is a fully qualified
     * class name, a simple class name, a package followed by {@code .*} for the classes of that package, or
     * a package followed by {@code .**} for the classes of that package and of the packages below it, as
     * for {@code quarkus.arc.exclude-types}. A class that is named brings the classes nested in it.
     */
    boolean selects(String className) {
        return (includeClasses.isEmpty() || matchesAnyOf(includeClasses, className))
                && !matchesAnyOf(excludeClasses, className);
    }

    static MutantSelection of(MutationTestingBuildTimeConfig config) {
        return new MutantSelection(config.mutators().security(), config.mutators().transaction(),
                config.mutators().validation(), config.includeClasses().orElse(List.of()),
                config.excludeClasses().orElse(List.of()));
    }

    private static boolean matchesAnyOf(List<String> patterns, String className) {
        int packageEnd = className.lastIndexOf('.');
        String packageName = packageEnd < 0 ? "" : className.substring(0, packageEnd);
        int nested = className.indexOf('$', packageEnd + 1);
        String topLevelClass = nested < 0 ? className : className.substring(0, nested);
        for (String pattern : patterns) {
            boolean matches;
            if (pattern.endsWith(PACKAGE_AND_BELOW)) {
                String named = pattern.substring(0, pattern.length() - PACKAGE_AND_BELOW.length());
                matches = packageName.equals(named) || packageName.startsWith(named + ".");
            } else if (pattern.endsWith(PACKAGE)) {
                matches = packageName.equals(pattern.substring(0, pattern.length() - PACKAGE.length()));
            } else if (pattern.contains(".")) {
                matches = pattern.equals(className) || pattern.equals(topLevelClass);
            } else {
                matches = pattern.equals(className.substring(packageEnd + 1))
                        || pattern.equals(topLevelClass.substring(packageEnd + 1));
            }
            if (matches) {
                return true;
            }
        }
        return false;
    }
}
