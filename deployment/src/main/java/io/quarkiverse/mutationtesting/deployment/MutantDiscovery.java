package io.quarkiverse.mutationtesting.deployment;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotNull;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.Switchability;

/**
 * Finds the annotation mutants of the indexed classes and decides which of them can be switched at run time.
 */
final class MutantDiscovery {

    private static final String CONSTRAINTS_PACKAGE = NotNull.class.getPackageName();

    private static final Set<DotName> SECURITY_ON_METHOD = Set.of(
            DotNames.ROLES_ALLOWED,
            DotNames.DENY_ALL,
            DotNames.AUTHENTICATED,
            DotNames.PERMISSIONS_ALLOWED);

    private static final Set<DotName> SECURITY_ON_CLASS = Set.of(
            DotNames.ROLES_ALLOWED,
            DotNames.DENY_ALL,
            DotNames.PERMIT_ALL,
            DotNames.AUTHENTICATED,
            DotNames.PERMISSIONS_ALLOWED,
            DotNames.PERMISSIONS_ALLOWED_LIST);

    private static final Set<String> TRANSACTION_TYPES_THAT_REJECT_THE_CALL = Set.of(
            Transactional.TxType.MANDATORY.name(),
            Transactional.TxType.NEVER.name());

    private static final Set<DotName> LATER_RESULTS = Set.of(
            DotNames.UNI,
            DotNames.MULTI,
            DotNames.COMPLETION_STAGE,
            DotNames.COMPLETABLE_FUTURE,
            DotNames.FLOW_PUBLISHER,
            DotNames.REACTIVE_STREAMS_PUBLISHER);

    /**
     * Prefixes and not classes, because each of them covers several packages of test annotations.
     */
    private static final List<String> TEST_ANNOTATION_PACKAGES = List.of("org.junit.", "io.quarkus.test.");

    private static final Comparator<Mutant> STABLE_ORDER = Comparator.comparing(Mutant::className)
            .thenComparing(Mutant::methodName)
            .thenComparing(Mutant::methodDescriptor)
            .thenComparingInt(Mutant::parameterIndex)
            .thenComparing(Mutant::annotation);

    private MutantDiscovery() {
    }

    /**
     * The selected mutants of the application classes, in a stable order. Test classes are not mutated.
     */
    static Map<Mutant, Switchability> mutants(IndexView index, MutantSelection selection) {
        List<Mutant> found = new ArrayList<>();
        for (ClassInfo declaring : index.getKnownClasses()) {
            if (isPartOfATestClass(index, declaring) || !selection.selects(declaring.name().toString())) {
                continue;
            }
            for (MethodInfo method : declaring.methods()) {
                for (AnnotationInstance annotation : method.annotations()) {
                    if (annotation.runtimeVisible() && isMutated(annotation.name(), selection)) {
                        addMutant(found, method, annotation);
                    }
                }
            }
        }
        found.sort(STABLE_ORDER);
        Map<Mutant, Switchability> mutants = new LinkedHashMap<>();
        for (Mutant mutant : found) {
            mutants.put(mutant, switchability(index, mutant));
        }
        return mutants;
    }

    private static boolean isPartOfATestClass(IndexView index, ClassInfo declaring) {
        String name = declaring.name().toString();
        int nested = name.indexOf('$');
        ClassInfo topLevel = nested < 0 ? declaring : index.getClassByName(DotName.createSimple(name.substring(0, nested)));
        return isTestClass(declaring) || topLevel != null && isTestClass(topLevel);
    }

    private static boolean isTestClass(ClassInfo candidate) {
        for (AnnotationInstance annotation : candidate.annotations()) {
            String name = annotation.name().toString();
            for (String testPackage : TEST_ANNOTATION_PACKAGES) {
                if (name.startsWith(testPackage)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addMutant(List<Mutant> mutants, MethodInfo method, AnnotationInstance annotation) {
        AnnotationTarget target = annotation.target();
        int parameterIndex;
        if (target.kind() == AnnotationTarget.Kind.METHOD) {
            parameterIndex = ActiveMutant.ON_METHOD;
        } else if (target.kind() == AnnotationTarget.Kind.METHOD_PARAMETER) {
            parameterIndex = target.asMethodParameter().position();
        } else {
            return;
        }
        mutants.add(new Mutant(method.declaringClass().name().toString(), method.name(), method.descriptor(),
                annotation.name().toString(), parameterIndex));
    }

    private static boolean isMutated(DotName annotation, MutantSelection selection) {
        return selection.security() && SECURITY_ON_METHOD.contains(annotation)
                || selection.transaction() && DotNames.TRANSACTIONAL.equals(annotation)
                || selection.validation() && (DotNames.VALID.equals(annotation) || isConstraint(annotation));
    }

    private static boolean isConstraint(DotName annotation) {
        return CONSTRAINTS_PACKAGE.equals(annotation.packagePrefix());
    }

    private static Switchability switchability(IndexView index, Mutant mutant) {
        DotName annotation = DotName.createSimple(mutant.annotation());
        boolean onMethod = mutant.parameterIndex() == ActiveMutant.ON_METHOD;
        boolean security = onMethod && SECURITY_ON_METHOD.contains(annotation);
        boolean transaction = onMethod && DotNames.TRANSACTIONAL.equals(annotation);
        boolean validation = DotNames.VALID.equals(annotation)
                || isConstraint(annotation) && !mutant.annotation().contains("$");
        if (!security && !transaction && !validation) {
            return Switchability.NO_SWITCH_FOR_ANNOTATION;
        }
        ClassInfo declaring = index.getClassByName(DotName.createSimple(mutant.className()));
        MethodInfo mutated = null;
        int sameName = 0;
        for (MethodInfo method : declaring.methods()) {
            if (method.name().equals(mutant.methodName())) {
                sameName++;
                if (method.descriptor().equals(mutant.methodDescriptor())) {
                    mutated = method;
                }
            }
        }
        if (sameName != 1 || mutated == null) {
            return Switchability.OVERLOADED_METHOD;
        }
        if (validation) {
            return declaring.isInterface() || Modifier.isAbstract(declaring.flags())
                    ? Switchability.DECLARED_IN_ABSTRACT_TYPE
                    : Switchability.SWITCHABLE;
        }
        if (security) {
            return hasAnyOf(declaring, SECURITY_ON_CLASS) ? Switchability.SAME_KIND_ON_CLASS : Switchability.SWITCHABLE;
        }
        if (hasAnyOf(declaring, Set.of(DotNames.TRANSACTIONAL))) {
            return Switchability.SAME_KIND_ON_CLASS;
        }
        AnnotationValue type = mutated.declaredAnnotation(DotNames.TRANSACTIONAL).value();
        if (type != null && TRANSACTION_TYPES_THAT_REJECT_THE_CALL.contains(type.asEnum())) {
            return Switchability.TRANSACTION_REJECTS_CALL;
        }
        return LATER_RESULTS.contains(mutated.returnType().name())
                ? Switchability.LATER_RESULT
                : Switchability.SWITCHABLE;
    }

    private static boolean hasAnyOf(ClassInfo declaring, Set<DotName> annotations) {
        for (AnnotationInstance annotation : declaring.declaredAnnotations()) {
            if (annotations.contains(annotation.name())) {
                return true;
            }
        }
        return false;
    }
}
