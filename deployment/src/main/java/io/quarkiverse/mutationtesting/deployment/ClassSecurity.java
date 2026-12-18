package io.quarkiverse.mutationtesting.deployment;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;

/**
 * The security annotation of a class, which applies to a method once the one of the method is gone.
 */
final class ClassSecurity {

    private static final Set<DotName> CHECKED_WITHOUT_THE_METHOD = Set.of(
            DotNames.ROLES_ALLOWED,
            DotNames.DENY_ALL,
            DotNames.PERMIT_ALL,
            DotNames.AUTHENTICATED);

    private static final Set<DotName> PERMISSIONS = Set.of(
            DotNames.PERMISSIONS_ALLOWED,
            DotNames.PERMISSIONS_ALLOWED_LIST);

    private ClassSecurity() {
    }

    /**
     * Whether the class asks for a permission. Such a check can depend on the arguments of the method that it
     * guards, so it is not one check for the whole class and the switch cannot apply it to another method.
     */
    static boolean asksForAPermission(ClassInfo declaring) {
        for (AnnotationInstance annotation : declaring.declaredAnnotations()) {
            if (PERMISSIONS.contains(annotation.name())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The security annotations of the indexed classes whose check is the same for every method of the class.
     */
    static List<AnnotationInstance> checkedWithoutTheMethod(IndexView index) {
        List<AnnotationInstance> found = new ArrayList<>();
        for (ClassInfo declaring : index.getKnownClasses()) {
            if (asksForAPermission(declaring)) {
                continue;
            }
            for (AnnotationInstance annotation : declaring.declaredAnnotations()) {
                if (CHECKED_WITHOUT_THE_METHOD.contains(annotation.name())) {
                    found.add(annotation);
                    break;
                }
            }
        }
        return found;
    }
}
