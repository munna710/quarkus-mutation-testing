package io.quarkiverse.mutationtesting.runtime;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.executable.ExecutableValidator;

/**
 * Validates a method call and leaves out the violations that the active mutant would not produce.
 * <p>
 * Without a constraint, the violation of that constraint on that element is gone and the others stay.
 * Without {@code @Valid}, the violations found inside the value are gone and the violations of the
 * constraints on the element itself stay.
 * <p>
 * A constraint or {@code @Valid} can be declared by an interface or a class above the one of the called
 * method. The mutant of that declaration acts on the call as well, and what another declaration of the same
 * method asks for stays.
 */
final class SwitchableExecutableValidator implements ExecutableValidator {

    private static final String VALID = "jakarta.validation.Valid";

    private final ExecutableValidator original;
    private final Map<Method, List<Method>> declarations;

    /**
     * @param declarations every method that was validated so far, with itself and the methods it overrides
     */
    SwitchableExecutableValidator(ExecutableValidator original, Map<Method, List<Method>> declarations) {
        this.original = original;
        this.declarations = declarations;
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateParameters(T object, Method method, Object[] parameterValues,
            Class<?>... groups) {
        List<Method> declared = declarationsOf(method);
        reached(declared);
        return withoutActiveMutant(original.validateParameters(object, method, parameterValues, groups), declared);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateReturnValue(T object, Method method, Object returnValue,
            Class<?>... groups) {
        List<Method> declared = declarationsOf(method);
        reached(declared);
        return withoutActiveMutant(original.validateReturnValue(object, method, returnValue, groups), declared);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorParameters(Constructor<? extends T> constructor,
            Object[] parameterValues, Class<?>... groups) {
        return original.validateConstructorParameters(constructor, parameterValues, groups);
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateConstructorReturnValue(Constructor<? extends T> constructor,
            T createdObject, Class<?>... groups) {
        return original.validateConstructorReturnValue(constructor, createdObject, groups);
    }

    private List<Method> declarationsOf(Method method) {
        List<Method> declared = declarations.get(method);
        if (declared == null) {
            declared = methodAndTheOnesItOverrides(method);
            declarations.put(method, declared);
        }
        return declared;
    }

    private static List<Method> methodAndTheOnesItOverrides(Method method) {
        List<Method> found = new ArrayList<>();
        found.add(method);
        Set<Class<?>> visited = new HashSet<>();
        Deque<Class<?>> toVisit = new ArrayDeque<>();
        addSupertypes(method.getDeclaringClass(), toVisit);
        while (!toVisit.isEmpty()) {
            Class<?> type = toVisit.poll();
            if (visited.add(type)) {
                for (Method candidate : type.getDeclaredMethods()) {
                    if (isOverridden(candidate, method)) {
                        found.add(candidate);
                    }
                }
                addSupertypes(type, toVisit);
            }
        }
        return List.copyOf(found);
    }

    private static void addSupertypes(Class<?> type, Deque<Class<?>> supertypes) {
        if (type.getSuperclass() != null) {
            supertypes.add(type.getSuperclass());
        }
        for (Class<?> implemented : type.getInterfaces()) {
            supertypes.add(implemented);
        }
    }

    private static boolean isOverridden(Method candidate, Method by) {
        if (!candidate.getName().equals(by.getName()) || candidate.isBridge()
                || Modifier.isStatic(candidate.getModifiers()) || Modifier.isPrivate(candidate.getModifiers())
                || candidate.getParameterCount() != by.getParameterCount()) {
            return false;
        }
        Class<?>[] expected = candidate.getParameterTypes();
        Class<?>[] actual = by.getParameterTypes();
        for (int i = 0; i < expected.length; i++) {
            if (!expected[i].isAssignableFrom(actual[i])) {
                return false;
            }
        }
        return true;
    }

    private static void reached(List<Method> declared) {
        for (Method declaration : declared) {
            MutantCoverage.reached(declaration.getDeclaringClass().getName(), declaration.getName(),
                    ActiveMutant.parameterTypesOf(declaration));
        }
    }

    private static <T> Set<ConstraintViolation<T>> withoutActiveMutant(Set<ConstraintViolation<T>> violations,
            List<Method> declared) {
        if (violations.isEmpty() || ActiveMutant.current() == null) {
            return violations;
        }
        Removed removed = removedByActiveMutant(declared);
        if (removed == null) {
            return violations;
        }
        boolean cascade = removed.annotation().equals(VALID);
        if (cascade && isDeclaredByAnother(removed, declared)) {
            return violations;
        }
        Annotation constraint = cascade ? null : annotationOn(removed.from(), removed.parameterIndex(), removed.annotation());
        Set<ConstraintViolation<T>> remaining = new LinkedHashSet<>();
        boolean constraintRemoved = false;
        for (ConstraintViolation<T> violation : violations) {
            Place place = placeOf(violation);
            boolean gone = false;
            if (place != null && place.parameterIndex() == removed.parameterIndex()) {
                if (cascade) {
                    gone = place.insideTheValue();
                } else if (!place.insideTheValue() && !constraintRemoved) {
                    Annotation violated = violation.getConstraintDescriptor().getAnnotation();
                    gone = constraint == null
                            ? violated.annotationType().getName().equals(removed.annotation())
                            : violated.equals(constraint);
                    constraintRemoved = gone;
                }
            }
            if (!gone) {
                remaining.add(violation);
            }
        }
        return remaining;
    }

    private static Removed removedByActiveMutant(List<Method> declared) {
        for (Method declaration : declared) {
            String className = declaration.getDeclaringClass().getName();
            for (int index = ActiveMutant.ON_METHOD; index < declaration.getParameterCount(); index++) {
                String annotation = ActiveMutant.annotationRemovedFrom(className, declaration.getName(),
                        ActiveMutant.parameterTypesOf(declaration), index);
                if (annotation != null) {
                    return new Removed(declaration, index, annotation);
                }
            }
        }
        return null;
    }

    private static boolean isDeclaredByAnother(Removed removed, List<Method> declared) {
        for (Method declaration : declared) {
            if (declaration != removed.from()
                    && annotationOn(declaration, removed.parameterIndex(), removed.annotation()) != null) {
                return true;
            }
        }
        return false;
    }

    private static Annotation annotationOn(Method method, int parameterIndex, String annotationName) {
        Annotation[] onElement = parameterIndex == ActiveMutant.ON_METHOD ? method.getAnnotations()
                : method.getParameterAnnotations()[parameterIndex];
        for (Annotation annotation : onElement) {
            if (annotation.annotationType().getName().equals(annotationName)) {
                return annotation;
            }
        }
        return null;
    }

    private static Place placeOf(ConstraintViolation<?> violation) {
        Iterator<Path.Node> path = violation.getPropertyPath().iterator();
        if (!path.hasNext()) {
            return null;
        }
        path.next();
        if (!path.hasNext()) {
            return null;
        }
        Path.Node element = path.next();
        int parameterIndex;
        if (element.getKind() == ElementKind.PARAMETER) {
            parameterIndex = element.as(Path.ParameterNode.class).getParameterIndex();
        } else if (element.getKind() == ElementKind.RETURN_VALUE) {
            parameterIndex = ActiveMutant.ON_METHOD;
        } else {
            return null;
        }
        boolean insideTheValue = false;
        while (path.hasNext()) {
            ElementKind kind = path.next().getKind();
            if (kind == ElementKind.PROPERTY || kind == ElementKind.BEAN) {
                insideTheValue = true;
            }
        }
        return new Place(parameterIndex, insideTheValue);
    }

    /**
     * What the active mutant takes away: an annotation of one declaration of the called method.
     *
     * @param parameterIndex the index of the parameter, or {@link ActiveMutant#ON_METHOD} for the method itself
     */
    private record Removed(Method from, int parameterIndex, String annotation) {
    }

    /**
     * Where a violation was found: on a parameter or on the return value, or inside the value that is there.
     */
    private record Place(int parameterIndex, boolean insideTheValue) {
    }
}
