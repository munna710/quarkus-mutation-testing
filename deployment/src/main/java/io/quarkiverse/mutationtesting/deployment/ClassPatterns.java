package io.quarkiverse.mutationtesting.deployment;

import java.util.List;

/**
 * The patterns that name classes in the configuration, as for {@code quarkus.arc.exclude-types}: a fully
 * qualified class name, a simple class name, a package followed by {@code .*} for the classes of that
 * package, or a package followed by {@code .**} for the classes of that package and of the packages below
 * it. A class that is named brings the classes nested in it.
 */
final class ClassPatterns {

    private static final String PACKAGE = ".*";

    private static final String PACKAGE_AND_BELOW = ".**";

    private ClassPatterns() {
    }

    /**
     * @param include the classes that are chosen, every class when empty
     * @param exclude the classes that are not chosen, whatever is included
     */
    static boolean select(List<String> include, List<String> exclude, String className) {
        return (include.isEmpty() || matchesAnyOf(include, className)) && !matchesAnyOf(exclude, className);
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
